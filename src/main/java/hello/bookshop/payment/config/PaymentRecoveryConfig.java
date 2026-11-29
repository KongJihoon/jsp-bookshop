package hello.bookshop.payment.config;

import hello.bookshop.payment.dto.response.PaymentRecoveryResponse;
import hello.bookshop.payment.service.PaymentRecoveryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Slf4j
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@RequiredArgsConstructor
@ConditionalOnProperty(
        prefix = "payment.recovery",
        name = "enabled",
        havingValue = "true"
)
public class PaymentRecoveryConfig {

    private final PaymentRecoveryService paymentRecoveryService;

    @Scheduled(
            initialDelay = 60000,
            fixedDelay = 60000
    )
    public void recoveryPayments() {
        try {
            paymentRecoveryService.recoveryPendingPayments();
        } catch (RuntimeException e) {
            log.error("미완료 결제 대상 조회 또는 재확인 실행 실패", e);
        }
    }

}
