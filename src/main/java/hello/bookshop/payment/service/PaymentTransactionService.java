package hello.bookshop.payment.service;

import hello.bookshop.common.exception.member.MemberNotFoundException;
import hello.bookshop.common.exception.member.NotLoginMemberException;
import hello.bookshop.common.exception.order.OrderInfoException;
import hello.bookshop.common.exception.payment.TossPaymentException;
import hello.bookshop.common.exception.product.StockQuantityExceedException;
import hello.bookshop.order.dto.response.OrderFormItemResponse;
import hello.bookshop.order.mapper.OrderMapper;
import hello.bookshop.order.type.OrderStatus;
import hello.bookshop.payment.domain.Payment;
import hello.bookshop.payment.dto.response.PaymentProcessingStartResponse;
import hello.bookshop.payment.dto.response.TossConfirmResponse;
import hello.bookshop.payment.mapper.PaymentMapper;
import hello.bookshop.payment.type.PaymentMethod;
import hello.bookshop.payment.type.PaymentStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class PaymentTransactionService {

    private final PaymentMapper paymentMapper;
    private final OrderMapper orderMapper;


    @Transactional
    public PaymentProcessingStartResponse startProcessing(
            Long memberId,
            String paymentKey,
            String tossOrderId,
            Integer amount
    ) {

        validateRequest(memberId, paymentKey, tossOrderId, amount);

        Payment payment = findPaymentForUpdate(memberId, tossOrderId);

        if (!payment.getAmount().equals(amount)) {
            throw new OrderInfoException("결제 금액이 일치하지 않습니다.");
        }

        if (payment.getPaymentKey() != null && !payment.getPaymentKey().equals(paymentKey)) {
            throw new OrderInfoException("기존 결제와 다른 결제 키입니다.");
        }

        PaymentStatus currentStatus = payment.getPaymentStatus();

        if (currentStatus == PaymentStatus.PROCESSING || currentStatus == PaymentStatus.PAID) {
            if (payment.getPaymentKey() == null) {
                throw new IllegalStateException("처리 중이거나 완료된 결제에 결제 키가 없습니다.");
            }

            return new PaymentProcessingStartResponse(payment, false);
        }

        if (currentStatus != PaymentStatus.READY) {
            throw new OrderInfoException("현재 결제 상태에서는 처리를 시작할 수 없습니다.");
        }

        String approvalIdempotencyKey = resolveIdempotencyKey(payment.getApprovalIdempotencyKey());
        String cancelIdempotencyKey = resolveIdempotencyKey(payment.getCancelIdempotencyKey());

        int updatedCount = paymentMapper.startProcessing(
                payment.getPaymentId(),
                memberId,
                paymentKey,
                amount,
                approvalIdempotencyKey,
                cancelIdempotencyKey
        );

        if (updatedCount != 1) {
            throw new OrderInfoException("현재 주문 상태에서는 결제 처리를 시작할 수 없습니다.");
        }

        Payment processingPayment = paymentMapper.findByTossOrderIdAndMemberId(tossOrderId, memberId)
                .orElseThrow(() -> new IllegalStateException("처리 시작 상태로 변경한 결제 정보를 찾을 수 없습니다."));

        return new PaymentProcessingStartResponse(processingPayment, true);

    }

    @Transactional
    public Long completePayment(Long memberId, String tossOrderId, TossConfirmResponse response) {

        validateMemberAndOrder(memberId, tossOrderId);

        Payment payment = findPaymentForUpdate(memberId, tossOrderId);

        validateApprovedResponse(payment, response);

        OrderStatus orderStatus = orderMapper.findOrderStatusByOrderId(payment.getOrderId());

        if (payment.getPaymentStatus() == PaymentStatus.PAID) {
            validatePaidOrderStatus(orderStatus);

            return payment.getOrderId();
        }

        if (payment.getPaymentStatus() != PaymentStatus.PROCESSING || orderStatus != OrderStatus.READY) {
            throw new OrderInfoException("현재 주문 또는 결제 상태에서는 결제를 확정할 수 없습니다.");
        }

        PaymentMethod paymentMethod = PaymentMethod.from(response.getMethod(), response.getEasyPayProvider());


        if (paymentMethod == PaymentMethod.UNKNOWN) {
            throw invalidPaymentResponse("지원하는 결제 수단이 아닙니다.");
        }

        List<OrderFormItemResponse> items = orderMapper.findOrderItemsForPayment(payment.getOrderId());

        validateOrderItems(payment, items);


        decreaseStock(items);

        int paymentUpdatedCount = paymentMapper.completePayment(payment.getPaymentId(), memberId, payment.getPaymentKey(), paymentMethod);

        if (paymentUpdatedCount != 1) {
            throw new IllegalStateException("결제 상태를 확정하지 못했습니다.");
        }

        int orderUpdatedCount = orderMapper.updateOrderStatus(payment.getOrderId(), OrderStatus.PAID);

        if (orderUpdatedCount != 1) {
            throw new IllegalStateException("주문 확정 상태를 저장하지 못했습니다.");
        }

        paymentMapper.deleteUnchangedCartItems(memberId, payment.getOrderId());

        return payment.getOrderId();

    }

    private void decreaseStock(List<OrderFormItemResponse> items) {

        List<OrderFormItemResponse> sortedItems = items.stream()
                .sorted(Comparator.comparing(OrderFormItemResponse::getProductId))
                .toList();

        for (OrderFormItemResponse item : sortedItems) {
            int updatedCount = orderMapper.decreaseProductStock(item.getProductId(), item.getQuantity());

            if (updatedCount != 1) {
                throw new StockQuantityExceedException("재고 수량을 초과한 상품이 존재합니다.");
            }
        }


    }

    private void validateOrderItems(Payment payment, List<OrderFormItemResponse> items) {

        if (items == null || items.isEmpty()) {
            throw new IllegalStateException(
                    "결제를 확정할 주문 상품이 없습니다."
            );
        }

        long totalAmount = 0L;

        for (OrderFormItemResponse item : items) {
            if (item.getProductId() == null
                    || item.getPrice() == null
                    || item.getPrice() < 0
                    || item.getQuantity() == null
                    || item.getQuantity() <= 0) {
                throw new IllegalStateException(
                        "주문 상품의 가격 또는 수량 정보가 올바르지 않습니다."
                );
            }

            totalAmount +=
                    (long) item.getPrice() * item.getQuantity();
        }

        if (totalAmount != payment.getAmount().longValue()) {
            throw new IllegalStateException(
                    "주문 상품 합계와 결제 금액이 일치하지 않습니다."
            );
        }
    }

    private void validatePaidOrderStatus(OrderStatus orderStatus) {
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

    private void validateApprovedResponse(Payment payment, TossConfirmResponse response) {
        if (response == null) {
            throw invalidPaymentResponse(
                    "PG 승인 응답을 확인할 수 없습니다."
            );
        }

        if (!"DONE".equals(response.getStatus())) {
            throw invalidPaymentResponse(
                    "PG 결제 승인 완료 상태가 아닙니다."
            );
        }

        if (!payment.getTossOrderId().equals(response.getOrderId())) {
            throw invalidPaymentResponse(
                    "PG 응답의 주문번호가 일치하지 않습니다."
            );
        }

        if (payment.getPaymentKey() == null) {
            throw new IllegalStateException(
                    "결제 처리에 필요한 결제 키가 저장되어 있지 않습니다."
            );
        }

        if (!payment.getPaymentKey().equals(response.getPaymentKey())) {
            throw invalidPaymentResponse(
                    "PG 응답의 결제 키가 일치하지 않습니다."
            );
        }

        if (!payment.getAmount().equals(response.getTotalAmount())) {
            throw invalidPaymentResponse(
                    "PG 응답의 결제 금액이 일치하지 않습니다."
            );
        }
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

    private void validateMemberAndOrder(Long memberId, String tossOrderId) {
        if (memberId == null || memberId <= 0) {
            throw new NotLoginMemberException("로그인 후 이용해 주세요.");
        }

        if (tossOrderId == null || tossOrderId.isBlank() || tossOrderId.length() > 64) {
            throw new OrderInfoException("올바른 주문번호가 필요합니다.");
        }
    }

    private void validateRequest(
            Long memberId,
            String paymentKey,
            String tossOrderId,
            Integer amount
    ) {

        if (memberId == null || memberId <= 0) {
            throw new NotLoginMemberException("로그인 후 이용해주세요.");
        }

        if (paymentKey == null || paymentKey.isBlank() || paymentKey.length() > 200) {
            throw new OrderInfoException("올바른 결제 키가 필요합니다.");
        }

        if (tossOrderId == null
                || tossOrderId.isBlank()
                || tossOrderId.length() > 64) {
            throw new OrderInfoException(
                    "올바른 주문번호가 필요합니다."
            );
        }

        if (amount == null || amount <= 0) {
            throw new OrderInfoException(
                    "올바른 결제 금액이 필요합니다."
            );
        }
    }

    private String resolveIdempotencyKey(String savedKey) {
        if (savedKey == null) {
            return UUID.randomUUID().toString();
        }

        if (savedKey.isBlank()) {
            throw new IllegalStateException("저장된 멱등키가 빈 문자열입니다.");
        }

        return savedKey;
    }

    private Payment findPaymentForUpdate(Long memberId, String tossOrderId) {
        return paymentMapper.findByTossOrderIdAndMemberIdForUpdate(tossOrderId, memberId)
                .orElseThrow(() -> new OrderInfoException("결제 정보를 찾을 수 없습니다."));
    }

}
