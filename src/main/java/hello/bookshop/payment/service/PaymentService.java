package hello.bookshop.payment.service;

import hello.bookshop.common.exception.order.OrderInfoException;
import hello.bookshop.common.exception.payment.TossPaymentException;
import hello.bookshop.common.exception.product.StockQuantityExceedException;
import hello.bookshop.order.dto.response.OrderFormItemResponse;
import hello.bookshop.order.mapper.OrderMapper;
import hello.bookshop.order.type.OrderStatus;
import hello.bookshop.payment.client.TossPaymentClient;
import hello.bookshop.payment.domain.Payment;
import hello.bookshop.payment.dto.request.TossCancelRequest;
import hello.bookshop.payment.dto.request.TossConfirmRequest;
import hello.bookshop.payment.dto.response.PaymentProcessingStartResponse;
import hello.bookshop.payment.dto.response.TossConfirmResponse;
import hello.bookshop.payment.dto.response.TossPaymentResponse;
import hello.bookshop.payment.mapper.PaymentMapper;
import hello.bookshop.payment.type.PaymentMethod;
import hello.bookshop.payment.type.PaymentStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentService {

    private final PaymentTransactionService paymentTransactionService;

    private final PaymentStateService paymentStateService;

    private final TossPaymentClient tossPaymentClient;


    public Long confirmPayment(
            Long memberId,
            String paymentKey,
            String tossOrderId,
            Integer amount
    ) {
        validateNoTransaction();

        PaymentProcessingStartResponse startResponse = paymentTransactionService.startProcessing(memberId, paymentKey, tossOrderId, amount);

        Payment payment = startResponse.getPayment();

        if (!startResponse.isNewlyStarted()) {
            if (payment.getPaymentStatus() == PaymentStatus.PAID) {
                return payment.getOrderId();
            }

            throw new TossPaymentException(null, "PAYMENT_PROCESSING", "이미 처리 중인 결제입니다. 처리 결과를 확인 후 다시 시도해 주세요.");
        }

        TossConfirmResponse response;

        try {
            response = tossPaymentClient.confirm(
                    new TossConfirmRequest(payment.getPaymentKey(), payment.getTossOrderId(), payment.getAmount()),
                    payment.getApprovalIdempotencyKey()
            );
        } catch (TossPaymentException e) {
            recordErrorSafety(
                    memberId, tossOrderId, "PAYMENT_APPROVAL_CHECK_REQUIRED", e
            );
            throw e;
        } catch (RuntimeException e) {
            recordErrorSafety(memberId, tossOrderId, "PAYMENT_APPROVAL_CHECK_REQUIRED", e);

            throw new TossPaymentException(null, "PAYMENT_APPROVAL_CHECK_REQUIRED", "결제 승인 처리 결과를 확인해 주세요.", e);
        }


        return completeApprovedPayment(memberId, tossOrderId, response);
    }

    public Long completeApprovedPayment(Long memberId, String tossOrderId, TossConfirmResponse response) {

        validateNoTransaction();

        try {
            return paymentTransactionService.completePayment(memberId, tossOrderId, response);
        } catch (TossPaymentException e) {
            recordErrorSafety(memberId, tossOrderId, "TOSS_INVALID_PAYMENT_RESPONSE", e);

            throw e;
        } catch (StockQuantityExceedException e) {
            log.warn("재고 부족으로 주문 확정 실패. 주문번호={}", tossOrderId);

            return cancelApprovedPayment(memberId, tossOrderId);
        } catch (RuntimeException e) {
            recordErrorSafety(memberId, tossOrderId, "PAYMENT_CHECK_REQUIRED", e);


            throw new TossPaymentException(null, "PAYMENT_CHECK_REQUIRED", "결제 승인 후 주문 저장 결과를 확인해 주세요.", e);
        }

    }

    public Long cancelApprovedPayment(Long memberId, String tossOrderId) {
        validateNoTransaction();

        Payment payment;

        try {
            payment = paymentStateService.prepareCancellation(memberId, tossOrderId, "재고 부족으로 주문을 확정하지 못했습니다. 결제 승인을 취소합니다.");
        } catch (RuntimeException e) {
            recordErrorSafety(
                    memberId,
                    tossOrderId,
                    "PAYMENT_CANCEL_PREPARATION_FAILED",
                    e
            );

            throw new TossPaymentException(null, "PAYMENT_CANCEL_PREPARATION_FAILED", "결제 취소 전 주문 상태를 확인해야 합니다.", e);
        }

        if (payment.getPaymentStatus() == PaymentStatus.PAID) {
            return payment.getOrderId();
        }

        if (payment.getPaymentStatus() == PaymentStatus.CANCELED) {
            throw new OrderInfoException("주문을 확정하지 못했습니다.");
        }

        if (payment.getPaymentStatus() != PaymentStatus.CANCEL_PENDING) {
            throw new TossPaymentException(null, "PAYMENT_CANCEL_CHECK_REQUIRED", "결제 취소 처리 상태를 확인해주세요.", null);
        }

        try {
            TossPaymentResponse response = tossPaymentClient.cancelPayment(payment.getPaymentKey(), new TossCancelRequest(payment.getCancelReason()), payment.getCancelIdempotencyKey());

            paymentStateService.completeCancellation(memberId, tossOrderId, response);
        } catch (RuntimeException e) {
            recordErrorSafety(memberId, tossOrderId, "PAYMENT_CANCEL_CHECK_REQUIRED", e);

            throw new TossPaymentException(null, "PAYMENT_CANCEL_CHECK_REQUIRED", "결제 취소 처리 결과를 확인해주세요.", e);
        }

        throw new OrderInfoException("재고 부족으로 주문을 확정하지 못해 결제가 취소되었습니다.");
    }

    public Long failPayment(
            Long memberId,
            String tossOrderId,
            String message
    ) {
        Payment payment = paymentStateService.failPayment(
                memberId,
                tossOrderId,
                PaymentStatus.READY,
                "CHECKOUT_FAILED_CALLBACK",
                message
        );

        if (payment.getPaymentStatus() == PaymentStatus.PAID) {
            return payment.getOrderId();
        }

        if (payment.getPaymentStatus() == PaymentStatus.PROCESSING
                || payment.getPaymentStatus()
                == PaymentStatus.CANCEL_PENDING) {
            throw new TossPaymentException(null, "PAYMENT_CHECK_REQUIRED", "이미 처리 중인 결제입니다. 확인해주세요.");
        }

        return null;
    }

    private void validateNoTransaction() {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("PG 요청을 포함한 결제 흐름은 DB 트랜잭션 밖에서 수행됩니다.");
        }
    }

    public void recordErrorSafety(Long memberId, String tossOrderId, String defaultErrorCode, RuntimeException cause) {

        String errorCode = defaultErrorCode;

        if (cause instanceof TossPaymentException tossException) {
            errorCode = tossException.getErrorCode();
        }

        log.warn("결제 처리 결과 확인 필요, 주문번호={}, 오류코드={}", tossOrderId, errorCode, cause);

        try {
            paymentStateService.recordError(memberId, tossOrderId, errorCode, cause.getMessage());
        } catch (RuntimeException e) {
            log.error("결제 오류 기록 실패. 주문번호={}", tossOrderId, e);
        }

    }
}
