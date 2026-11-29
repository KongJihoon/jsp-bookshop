package hello.bookshop.payment.mapper;

import hello.bookshop.payment.dto.response.PaymentRecoveryResponse;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface PaymentRecoveryMapper {

    List<PaymentRecoveryResponse> findResponses(
            @Param("batchSize") int batchSize,
            @Param("maxRetries") int maxRetries
    );

    int claimRecovery(
            @Param("paymentId") Long paymentId,
            @Param("expectedRetryCount") int expectedRetryCount,
            @Param("maxRetries") int maxRetries
    );

    int deferRecovery(
            @Param("paymentId") Long paymentId,
            @Param("expectedRetryCount") int expectedRetryCount
    );

}
