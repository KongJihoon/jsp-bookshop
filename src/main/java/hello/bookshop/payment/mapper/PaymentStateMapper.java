package hello.bookshop.payment.mapper;

import hello.bookshop.payment.type.PaymentStatus;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PaymentStateMapper {

    int markFailed(
            @Param("paymentId") Long paymentId,
            @Param("expectedStatus")PaymentStatus expectedStatus,
            @Param("errorCode") String errorCode,
            @Param("errorMessage") String errorMessage
    );

    int prepareCancellation(
            @Param("paymentId") Long paymentId,
            @Param("cancelReason") String cancelReason
    );

    int completeCancellation(
            @Param("paymentId") Long paymentId
    );

    int recordError(
            @Param("paymentId") Long paymentId,
            @Param("expectedStatus") PaymentStatus expectedStatus,
            @Param("errorCode") String errorCode,
            @Param("errorMessage") String errorMessage
    );
}
