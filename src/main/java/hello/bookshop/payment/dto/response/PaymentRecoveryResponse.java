package hello.bookshop.payment.dto.response;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class PaymentRecoveryResponse {

    private Long paymentId;

    private Long memberId;

    private String tossOrderId;

    private int retryCount;

}
