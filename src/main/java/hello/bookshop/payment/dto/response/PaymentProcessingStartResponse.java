package hello.bookshop.payment.dto.response;

import hello.bookshop.payment.domain.Payment;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class PaymentProcessingStartResponse {


    private final Payment payment;

    private final boolean newlyStarted;
}
