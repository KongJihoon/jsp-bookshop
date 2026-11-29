package hello.bookshop.payment.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

@Configuration
public class TossPaymentConfig {


    @Bean
    public RestClient tossRestClient(RestClient.Builder builder, TossProperties tossProperties) {


        if (tossProperties.getApiUrl() == null) {
            throw new IllegalStateException("토스 API 주소가 설정되지 않았습니다.");
        }

        if (tossProperties.getConnectTimeoutSeconds() <= 0 || tossProperties.getReadTimeoutSeconds() <= 0) {
            throw new IllegalStateException("토스 API 타임아웃은 0보다 커야 합니다.");
        }

        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(tossProperties.getConnectTimeoutSeconds())).build();

        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);

        requestFactory.setReadTimeout(Duration.ofSeconds(tossProperties.getReadTimeoutSeconds()));


        return builder
                .baseUrl(tossProperties.getApiUrl())
                .requestFactory(requestFactory)
                .build();
    }
}
