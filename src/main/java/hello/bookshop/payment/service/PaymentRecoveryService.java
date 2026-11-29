package hello.bookshop.payment.service;

import hello.bookshop.common.exception.order.OrderInfoException;
import hello.bookshop.common.exception.payment.TossPaymentException;
import hello.bookshop.payment.client.TossPaymentClient;
import hello.bookshop.payment.domain.Payment;
import hello.bookshop.payment.dto.response.PaymentRecoveryResponse;
import hello.bookshop.payment.dto.response.TossConfirmResponse;
import hello.bookshop.payment.dto.response.TossPaymentResponse;
import hello.bookshop.payment.mapper.PaymentMapper;
import hello.bookshop.payment.mapper.PaymentRecoveryMapper;
import hello.bookshop.payment.type.PaymentStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentRecoveryService {

    private static final int BATCH_SIZE = 10;
    private static final int MAX_RETRIES = 5;

    private final PaymentRecoveryMapper paymentRecoveryMapper;
    private final PaymentMapper paymentMapper;
    private final TossPaymentClient tossPaymentClient;
    private final PaymentService paymentService;
    private final PaymentStateService paymentStateService;

    public void recoveryPendingPayments() {
        validateNoTransaction();

        List<PaymentRecoveryResponse> responses = paymentRecoveryMapper.findResponses(BATCH_SIZE, MAX_RETRIES);

        for (PaymentRecoveryResponse response : responses) {
            try {
                recoveryTarget(response);
            } catch (RuntimeException e) {
                log.error("결제 재확인 실패. 주문번호={}", response.getTossOrderId(), e);
            }
        }

    }

    private void recoveryTarget(PaymentRecoveryResponse response) {

        int claimCount = paymentRecoveryMapper.claimRecovery(response.getPaymentId(), response.getRetryCount(), MAX_RETRIES);

        if (claimCount != 1) {
            return;
        }

        try {
            recoveryPayment(response);
        } catch (RuntimeException e) {
            handleFailure(response, e);
        } finally {
            deferRecoverySafely(response);
        }

    }

    private void recoveryPayment(PaymentRecoveryResponse response) {
        Payment payment = findPayment(response);

        if (!isPending(payment.getPaymentStatus())) {
            return;
        }

        if (payment.getPaymentKey() == null
                || payment.getPaymentKey().isBlank()) {
            throw new TossPaymentException(
                    null,
                    "PAYMENT_KEY_MISSING",
                    "재확인에 필요한 결제 키가 존재하지 않습니다."
            );
        }

        TossPaymentResponse paymentResponse =
                tossPaymentClient.findPayment(
                        payment.getPaymentKey()
                );

        validateResponse(payment, paymentResponse);

        switch (paymentResponse.getStatus()) {
            case "DONE" -> recoveryApprovedPayment(
                    response,
                    payment,
                    paymentResponse
            );

            case "CANCELED" -> recoverCanceledPayment(
                    response,
                    paymentResponse
            );

            case "ABORTED", "EXPIRED" -> recoverFailedPayment(
                    response,
                    paymentResponse.getStatus()
            );

            default -> throw new TossPaymentException(
                    null,
                    "PAYMENT_STATUS_CHECK_REQUIRED",
                    "PG 결제 상태를 추가 확인해야 합니다: "
                            + paymentResponse.getStatus()
            );
        }
    }

    private void recoveryApprovedPayment(PaymentRecoveryResponse response, Payment payment, TossPaymentResponse paymentResponse) {

        if (payment.getPaymentStatus() == PaymentStatus.CANCEL_PENDING) {
            paymentService.cancelApprovedPayment(response.getMemberId(), response.getTossOrderId());

            return;
        }

        paymentService.completeApprovedPayment(response.getMemberId(), response.getTossOrderId(), toConfirmResponse(paymentResponse));

    }

    private void recoverCanceledPayment(
            PaymentRecoveryResponse response,
            TossPaymentResponse paymentResponse
    ) {
        Payment payment =
                paymentStateService.prepareCancellation(
                        response.getMemberId(),
                        response.getTossOrderId(),
                        "PG 조회에서 결제 취소가 확인되었습니다."
                );

        if (payment.getPaymentStatus() == PaymentStatus.PAID) {
            throw new TossPaymentException(null, "PAYMENT_STATE_MISMATCH", "PG는 취소 상태지만 DB는 결제 완료 상태입니다. 수동 확인이 필요합니다.");
        }

        if (payment.getPaymentStatus() == PaymentStatus.CANCELED) {
            return;
        }

        paymentStateService.completeCancellation(
                response.getMemberId(),
                response.getTossOrderId(),
                paymentResponse
        );
    }

    private void recoverFailedPayment(
            PaymentRecoveryResponse response,
            String pgStatus
    ) {
        Payment payment = paymentStateService.failPayment(
                response.getMemberId(),
                response.getTossOrderId(),
                PaymentStatus.PROCESSING,
                "PG_" + pgStatus,
                "PG 조회에서 결제 실패 또는 만료가 확인되었습니다."
        );

        if (payment.getPaymentStatus() == PaymentStatus.FAILED) {
            return;
        }

        throw new TossPaymentException(null, "PAYMENT_STATE_MISMATCH", "PG 실패 상태와 DB 결제 상태가 일치하지 않습니다. 수동 확인이 필요합니다."
        );
    }

    private TossConfirmResponse toConfirmResponse(
            TossPaymentResponse response
    ) {
        TossConfirmResponse confirmResponse =
                new TossConfirmResponse();

        confirmResponse.setPaymentKey(
                response.getPaymentKey()
        );
        confirmResponse.setOrderId(
                response.getOrderId()
        );
        confirmResponse.setStatus(
                response.getStatus()
        );
        confirmResponse.setMethod(
                response.getMethod()
        );
        confirmResponse.setTotalAmount(
                response.getTotalAmount()
        );
        confirmResponse.setBalanceAmount(
                response.getBalanceAmount()
        );

        if (response.getEasyPay() != null) {
            TossConfirmResponse.EasyPay easyPay =
                    new TossConfirmResponse.EasyPay();

            easyPay.setProvider(
                    response.getEasyPay().getProvider()
            );
            easyPay.setAmount(
                    response.getEasyPay().getAmount()
            );
            easyPay.setDiscountAmount(
                    response.getEasyPay().getDiscountAmount()
            );

            confirmResponse.setEasyPay(easyPay);
        }

        return confirmResponse;
    }

    private void handleFailure(
            PaymentRecoveryResponse response,
            RuntimeException cause
    ) {
        if (cause instanceof OrderInfoException
                && isFailedOrCanceled(response)) {
            log.info(
                    "결제 재확인 중 취소 또는 실패 처리 완료. 주문번호={}",
                    response.getTossOrderId()
            );

            return;
        }

        String errorCode = "PAYMENT_RECOVERY_FAILED";

        if (cause instanceof TossPaymentException tossException) {
            errorCode = tossException.getErrorCode();
        }

        try {
            paymentStateService.recordError(
                    response.getMemberId(),
                    response.getTossOrderId(),
                    errorCode,
                    cause.getMessage()
            );
        } catch (RuntimeException recordException) {
            log.error(
                    "결제 재확인 오류 기록 실패. 주문번호={}",
                    response.getTossOrderId(),
                    recordException
            );
        }

        int attemptCount = response.getRetryCount() + 1;

        if (attemptCount >= MAX_RETRIES) {
            log.error(
                    "결제 자동 재확인 한도 도달. 수동 확인 필요. "
                            + "주문번호={}, 횟수={}, 오류코드={}",
                    response.getTossOrderId(),
                    attemptCount,
                    errorCode,
                    cause
            );

            return;
        }

        log.warn(
                "결제 재확인 미완료. 주문번호={}, 횟수={}, 오류코드={}",
                response.getTossOrderId(),
                attemptCount,
                errorCode,
                cause
        );
    }

    private boolean isFailedOrCanceled(
            PaymentRecoveryResponse response
    ) {
        try {
            Payment payment = findPayment(response);

            return payment.getPaymentStatus()
                    == PaymentStatus.CANCELED
                    || payment.getPaymentStatus()
                    == PaymentStatus.FAILED;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void deferRecoverySafely(
            PaymentRecoveryResponse response
    ) {
        try {
            paymentRecoveryMapper.deferRecovery(
                    response.getPaymentId(),
                    response.getRetryCount() + 1
            );
        } catch (RuntimeException e) {
            log.error(
                    "다음 결제 재확인 시각 저장 실패. 주문번호={}",
                    response.getTossOrderId(),
                    e
            );
        }
    }

    private Payment findPayment(PaymentRecoveryResponse response) {
        return paymentMapper.findByTossOrderIdAndMemberId(response.getTossOrderId(), response.getMemberId())
                .orElseThrow(() -> new OrderInfoException("재확인 할 결제 정보를 찾을 수 없습니다."));
    }

    private boolean isPending(PaymentStatus status) {
        return status == PaymentStatus.PROCESSING || status == PaymentStatus.CANCEL_PENDING;
    }

    private void validateResponse(Payment payment, TossPaymentResponse response) {
        if (response == null || response.getStatus() == null || response.getStatus().isBlank()) {
            throw new TossPaymentException(null, "TOSS_INVALID_PAYMENT_RESPONSE", "PG 조회 응답의 결제 상태가 없습니다.");
        }

        if (!payment.getTossOrderId().equals(response.getOrderId())) {
            throw new TossPaymentException(null, "TOSS_INVALID_PAYMENT_RESPONSE", "PG 조회 응답의 주문번호가 일치하지 않습니다.");
        }

        if (!payment.getPaymentKey().equals(response.getPaymentKey())) {
            throw new TossPaymentException(null, "TOSS_INVALID_PAYMENT_RESPONSE", "PG 조회 응답의 결제 키가 일치하지 않습니다.");
        }

        if (!payment.getAmount().equals(response.getTotalAmount())) {
            throw new TossPaymentException(null, "TOSS_INVALID_PAYMENT_RESPONSE", "PG 조회 응답의 결제 금액이 일치하지 않습니다.");
        }
    }

    private void validateNoTransaction() {
        if (TransactionSynchronizationManager
                .isActualTransactionActive()) {
            throw new IllegalStateException(
                    "PG 재확인은 DB 트랜잭션 밖에서 실행해야 합니다."
            );
        }
    }

}
