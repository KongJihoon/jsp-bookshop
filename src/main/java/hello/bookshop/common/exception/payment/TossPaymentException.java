package hello.bookshop.common.exception.payment;

import lombok.Getter;

@Getter
public class TossPaymentException extends RuntimeException{

    private final Integer statusCode;

    private final String errorCode;

    public TossPaymentException(Integer statusCode, String errorCode, String message) {
        super(message);
        this.statusCode = statusCode;
        this.errorCode = errorCode;
    }

    public TossPaymentException(Integer statusCode, String errorCode, String message, Throwable cause) {
        super(message, cause);
        this.statusCode = statusCode;
        this.errorCode = errorCode;
    }
}
