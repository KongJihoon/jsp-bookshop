package hello.bookshop.payment.type;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum PaymentStatus {
    READY("결제대기"),
    PROCESSING("결제처리중"),
    PAID("결제완료"),
    FAILED("결제실패"),
    CANCEL_PENDING("결제취소처리중"),
    CANCELED("결제취소");

    private final String description;
}
