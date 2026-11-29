package hello.bookshop.payment.mapper;

import hello.bookshop.payment.domain.Payment;
import hello.bookshop.payment.type.PaymentMethod;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Optional;

@Mapper
public interface PaymentMapper {

    void save(Payment payment);

    Optional<Payment> findByTossOrderId(String tossOrderId);

    Optional<Payment> findByTossOrderIdAndMemberId(
            @Param("tossOrderId") String tossOrderId,
            @Param("memberId") Long memberId
    );

    Optional<Payment> findByTossOrderIdAndMemberIdForUpdate(
            @Param("tossOrderId") String tossOrderId,
            @Param("memberId") Long memberId
    );

    int startProcessing(
            @Param("paymentId") Long paymentId,
            @Param("memberId") Long memberId,
            @Param("paymentKey") String paymentKey,
            @Param("amount") Integer amount,
            @Param("approvalIdempotencyKey") String approvalIdempotencyKey,
            @Param("cancelIdempotencyKey") String cancelIdempotencyKey
    );

    int completePayment(
            @Param("paymentId") Long paymentId,
            @Param("memberId") Long memberId,
            @Param("paymentKey") String paymentKey,
            @Param("paymentMethod") PaymentMethod paymentMethod
    );

    int deleteUnchangedCartItems(
            @Param("memberId") Long memberId,
            @Param("orderId") Long orderId
    );

    void updatePaid(
            @Param("paymentId") Long paymentId,
            @Param("paymentKey") String paymentKey,
            @Param("paymentMethod") PaymentMethod paymentMethod
    );

    void updateFailed(
            @Param("tossOrderId") String tossOrderId,
            @Param("failedReason") String failedReason
    );

}
