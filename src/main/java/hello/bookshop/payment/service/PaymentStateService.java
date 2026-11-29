package hello.bookshop.payment.service;

import hello.bookshop.common.exception.member.NotLoginMemberException;
import hello.bookshop.common.exception.order.OrderInfoException;
import hello.bookshop.common.exception.payment.TossPaymentException;
import hello.bookshop.order.mapper.OrderMapper;
import hello.bookshop.order.type.OrderStatus;
import hello.bookshop.payment.domain.Payment;
import hello.bookshop.payment.dto.response.TossPaymentResponse;
import hello.bookshop.payment.mapper.PaymentMapper;
import hello.bookshop.payment.mapper.PaymentStateMapper;
import hello.bookshop.payment.type.PaymentStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static hello.bookshop.payment.type.PaymentStatus.CANCELED;

@Service
@RequiredArgsConstructor
public class PaymentStateService {

    private final PaymentMapper paymentMapper;
    private final PaymentStateMapper paymentStateMapper;
    private final OrderMapper orderMapper;


    @Transactional
    public Payment failPayment(
            Long memberId,
            String tossOrderId,
            PaymentStatus expectedStatus,
            String errorCode,
            String errorMessage
    ) {

        validateRequest(memberId, tossOrderId);

        if (expectedStatus != PaymentStatus.READY && expectedStatus != PaymentStatus.PROCESSING) {
            throw new IllegalArgumentException("실패 처리의 예상 상태가 올바르지 않습니다.");
        }

        Payment payment = findPaymentForUpdate(memberId, tossOrderId);

        if (payment.getPaymentStatus() != expectedStatus) {
            return payment;
        }

        validateOrderStatus(payment.getOrderId(), OrderStatus.READY);

        int updatedCount = paymentStateMapper.markFailed(
                payment.getPaymentId(),
                expectedStatus,
                normalize(
                        errorCode,
                        100,
                        "PAYMENT_FAILED"
                ),
                normalize(
                        errorMessage,
                        500,
                        "결제를 완료하지 못했습니다."
                )
        );

        if (updatedCount != 1) {
            throw new IllegalStateException("결제 실패 상태를 저장하지 못했습니다.");
        }

        updateOrderStatus(payment.getOrderId(), OrderStatus.FAILED);


        return findPayment(memberId, tossOrderId);
    }

    @Transactional
    public Payment prepareCancellation(Long memberId, String tossOrderId, String cancelReason) {
        validateRequest(memberId, tossOrderId);

        Payment payment = findPaymentForUpdate(memberId, tossOrderId);

        PaymentStatus currentStatus = payment.getPaymentStatus();

        if (currentStatus == PaymentStatus.PAID) {
            validatePaidOrderStatus(payment.getOrderId());

            return payment;
        }

        if (currentStatus == CANCELED) {
            validateOrderStatus(payment.getOrderId(), OrderStatus.CANCELED);

            return payment;
        }

        if (currentStatus != PaymentStatus.PROCESSING
                && currentStatus != PaymentStatus.CANCEL_PENDING) {
            throw new OrderInfoException(
                    "현재 결제 상태에서는 승인 취소를 준비할 수 없습니다."
            );
        }

        validateOrderStatus(payment.getOrderId(), OrderStatus.READY);

        validateCancellationKeys(payment);

        if (currentStatus == PaymentStatus.CANCEL_PENDING) {
            if (payment.getCancelReason() == null
                    || payment.getCancelReason().isBlank()) {
                throw new IllegalStateException(
                        "저장된 결제 취소 사유가 없습니다."
                );
            }

            return payment;
        }

        int updatedCount = paymentStateMapper.prepareCancellation(
                payment.getPaymentId(),
                normalize(
                        cancelReason,
                        200,
                        "주문 확정 실패로 결제를 취소합니다."
                )
        );

        if (updatedCount != 1) {
            throw new IllegalStateException("결제 취소 대기 상태를 저장하지 못했습니다.");
        }

        return findPayment(memberId, tossOrderId);

    }

    @Transactional
    public Long completeCancellation(
            Long memberId,
            String tossOrderId,
            TossPaymentResponse response
    ) {
        validateRequest(memberId, tossOrderId);

        Payment payment = findPaymentForUpdate(
                memberId,
                tossOrderId
        );

        validateCanceledResponse(payment, response);

        if (payment.getPaymentStatus() == PaymentStatus.CANCELED) {
            validateOrderStatus(
                    payment.getOrderId(),
                    OrderStatus.CANCELED
            );

            return payment.getOrderId();
        }

        if (payment.getPaymentStatus()
                != PaymentStatus.CANCEL_PENDING) {
            throw new OrderInfoException(
                    "현재 결제 상태에서는 취소를 확정할 수 없습니다."
            );
        }

        validateOrderStatus(
                payment.getOrderId(),
                OrderStatus.READY
        );

        int updatedCount =
                paymentStateMapper.completeCancellation(
                        payment.getPaymentId()
                );

        if (updatedCount != 1) {
            throw new IllegalStateException(
                    "결제 취소 완료 상태를 저장하지 못했습니다."
            );
        }

        updateOrderStatus(
                payment.getOrderId(),
                OrderStatus.CANCELED
        );

        return payment.getOrderId();
    }

    @Transactional
    public void recordError(
            Long memberId,
            String tossOrderId,
            String errorCode,
            String errorMessage
    ) {
        validateRequest(memberId, tossOrderId);

        Payment payment = findPaymentForUpdate(
                memberId,
                tossOrderId
        );

        PaymentStatus currentStatus =
                payment.getPaymentStatus();

        if (currentStatus != PaymentStatus.PROCESSING
                && currentStatus != PaymentStatus.CANCEL_PENDING) {
            return;
        }

        paymentStateMapper.recordError(
                payment.getPaymentId(),
                currentStatus,
                normalize(
                        errorCode,
                        100,
                        "PAYMENT_CHECK_REQUIRED"
                ),
                normalize(
                        errorMessage,
                        500,
                        "결제 처리 결과를 다시 확인해야 합니다."
                )
        );
    }

    private void validateCanceledResponse(
            Payment payment,
            TossPaymentResponse response
    ) {
        if (response == null) {
            throw invalidPaymentResponse(
                    "PG 취소 응답을 확인할 수 없습니다."
            );
        }

        if (!"CANCELED".equals(response.getStatus())) {
            throw invalidPaymentResponse(
                    "PG 결제의 전액 취소가 확인되지 않았습니다."
            );
        }

        if (!payment.getTossOrderId().equals(response.getOrderId())) {
            throw invalidPaymentResponse(
                    "PG 취소 응답의 주문번호가 일치하지 않습니다."
            );
        }

        if (payment.getPaymentKey() == null
                || !payment.getPaymentKey().equals(
                response.getPaymentKey()
        )) {
            throw invalidPaymentResponse(
                    "PG 취소 응답의 결제 키가 일치하지 않습니다."
            );
        }

        if (!payment.getAmount().equals(response.getTotalAmount())) {
            throw invalidPaymentResponse(
                    "PG 취소 응답의 최초 결제 금액이 일치하지 않습니다."
            );
        }

        if (!Integer.valueOf(0).equals(
                response.getBalanceAmount()
        )) {
            throw invalidPaymentResponse(
                    "PG 취소 응답의 잔여 금액이 0원이 아닙니다."
            );
        }
    }

    private void validateCancellationKeys(Payment payment) {
        if (payment.getPaymentKey() == null
                || payment.getPaymentKey().isBlank()) {
            throw new IllegalStateException(
                    "승인 취소에 필요한 결제 키가 없습니다."
            );
        }

        if (payment.getCancelIdempotencyKey() == null
                || payment.getCancelIdempotencyKey().isBlank()) {
            throw new IllegalStateException(
                    "승인 취소에 필요한 멱등키가 없습니다."
            );
        }
    }



    private void validatePaidOrderStatus(Long orderId) {
        OrderStatus orderStatus =
                orderMapper.findOrderStatusByOrderId(orderId);

        if (orderStatus == OrderStatus.PAID
                || orderStatus == OrderStatus.PREPARING
                || orderStatus == OrderStatus.SHIPPING
                || orderStatus == OrderStatus.DELIVERED) {
            return;
        }

        throw new IllegalStateException(
                "결제 완료 상태와 주문 상태가 일치하지 않습니다."
        );
    }


    private Payment findPayment(
            Long memberId,
            String tossOrderId
    ) {
        return paymentMapper.findByTossOrderIdAndMemberId(
                tossOrderId,
                memberId
        ).orElseThrow(
                () -> new IllegalStateException(
                        "변경한 결제 정보를 찾을 수 없습니다."
                )
        );
    }

    private void updateOrderStatus(
            Long orderId,
            OrderStatus orderStatus
    ) {
        int updatedCount = orderMapper.updateOrderStatus(
                orderId,
                orderStatus
        );

        if (updatedCount != 1) {
            throw new IllegalStateException(
                    "주문 상태를 저장하지 못했습니다."
            );
        }
    }

    private void validateOrderStatus(Long orderId, OrderStatus expectedStatus) {

        OrderStatus currentStatus = orderMapper.findOrderStatusByOrderId(orderId);

        if (currentStatus != expectedStatus) {
            throw new IllegalStateException("주문 상태와 결제 처리 단계가 일치하지 않습니다.");
        }
    }

    private Payment findPaymentForUpdate(Long memberId, String tossOrderId) {
        return paymentMapper.findByTossOrderIdAndMemberIdForUpdate(tossOrderId, memberId)
                .orElseThrow(() -> new OrderInfoException("결제 정보를 찾을 수 없습니다."));
    }

    private void validateRequest(Long memberId, String tossOrderId) {

        if (memberId == null || memberId <= 0) {
            throw new NotLoginMemberException("로그인 후 이용해주세요.");
        }

        if (tossOrderId == null || tossOrderId.isBlank() || tossOrderId.length() > 64) {
            throw new OrderInfoException("올바른 주문번호가 필요합니다.");
        }
    }

    private String normalize(
            String value,
            int maxLength,
            String defaultValue
    ) {
        String result = value;

        if (result == null || result.isBlank()) {
            result = defaultValue;
        }

        if (result.length() > maxLength) {
            return result.substring(0, maxLength);
        }

        return result;
    }

    private TossPaymentException invalidPaymentResponse(
            String message
    ) {
        return new TossPaymentException(
                null,
                "TOSS_INVALID_PAYMENT_RESPONSE",
                message
        );
    }

}
