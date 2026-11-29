package hello.bookshop.payment.dto.response;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class TossConfirmResponse {

    private String paymentKey;

    private String orderId;

    private String status;

    private String method;

    private Integer totalAmount;

    private Integer balanceAmount;

    private EasyPay easyPay;

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class EasyPay {
        private String provider;
        private Integer amount;
        private Integer discountAmount;
    }

    public String getEasyPayProvider() {
        if (easyPay == null) {
            return null;
        }

        return easyPay.getProvider();
    }
}
