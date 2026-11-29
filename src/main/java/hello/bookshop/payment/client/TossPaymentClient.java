package hello.bookshop.payment.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import hello.bookshop.common.exception.payment.TossErrorResponse;
import hello.bookshop.common.exception.payment.TossPaymentException;
import hello.bookshop.payment.config.TossProperties;
import hello.bookshop.payment.dto.request.TossCancelRequest;
import hello.bookshop.payment.dto.request.TossConfirmRequest;
import hello.bookshop.payment.dto.response.TossConfirmResponse;
import hello.bookshop.payment.dto.response.TossPaymentResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.*;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.function.Supplier;

@Component
public class TossPaymentClient {

    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private final TossProperties tossProperties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public TossPaymentClient(
            TossProperties tossProperties,
            @Qualifier("tossRestClient") RestClient restClient,
            ObjectMapper objectMapper
    ) {
        this.tossProperties = tossProperties;
        this.restClient = restClient;
        this.objectMapper = objectMapper;
    }

    public TossConfirmResponse confirm(TossConfirmRequest request) {
        return requestConfirm(request, null);
    }

    public TossConfirmResponse confirm(TossConfirmRequest request, String idempotencyKey) {

        validateIdempotencyKey(idempotencyKey);

        return requestConfirm(request, idempotencyKey);
    }

    public TossPaymentResponse findPayment(String paymentKey) {
        validatePaymentKey(paymentKey);

        return executeRequest(() -> restClient.get()
                .uri("/v1/payments/{paymentKey}", paymentKey)
                .header(
                        HttpHeaders.AUTHORIZATION,
                        createAuthorization()
                )
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .onStatus(HttpStatusCode::isError, this::handleError)
                .body(TossPaymentResponse.class)
        );
    }

    public TossPaymentResponse cancelPayment(String paymentKey, TossCancelRequest request, String idempotencyKey) {
        validatePaymentKey(paymentKey);
        validateIdempotencyKey(idempotencyKey);

        if (request == null
                || request.getCancelReason() == null
                || request.getCancelReason().isBlank()
                || request.getCancelReason().length() > 200) {
            throw new IllegalStateException(
                    "PG 취소 요청에 올바른 취소 사유가 필요합니다."
            );
        }

        return executeRequest(() -> restClient.post()
                .uri("/v1/payments/{paymentKey}/cancel", paymentKey)
                .header(HttpHeaders.AUTHORIZATION, createAuthorization())
                .header(IDEMPOTENCY_KEY, idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .onStatus(HttpStatusCode::isError, this::handleError)
                .body(TossPaymentResponse.class)
        );
    }



    private TossConfirmResponse requestConfirm(TossConfirmRequest request, String idempotencyKey) {

        validateConfirmRequest(request);

        return executeRequest(() -> {
            RestClient.RequestBodySpec requestSpec = restClient.post()
                    .uri(tossProperties.getConfirmUrl())
                    .header(
                            HttpHeaders.AUTHORIZATION,
                            createAuthorization()
                    )
                    .accept(MediaType.APPLICATION_JSON);

            if (idempotencyKey != null) {
                requestSpec.header(IDEMPOTENCY_KEY, idempotencyKey);
            }

            return requestSpec
                    .body(request)
                    .retrieve()
                    .onStatus(
                            HttpStatusCode::isError,
                            this::handleError
                    )
                    .body(TossConfirmResponse.class);
        });
    }

    private void handleError(HttpRequest request, ClientHttpResponse response) throws IOException {
        int statusCode = response.getStatusCode().value();

        TossErrorResponse errorResponse;

        try {
            errorResponse = objectMapper.readValue(response.getBody(), TossErrorResponse.class);
        } catch (IOException e) {
            throw new TossPaymentException(statusCode, "TOSS_INVALID_ERROR_RESPONSE", "토스 오류 응답을 해석할 수 없습니다.", e);
        }

        if (errorResponse == null || errorResponse.getCode() == null || errorResponse.getCode().isBlank()) {
            throw new TossPaymentException(
                    statusCode, "TOSS_INVALID_ERROR_RESPONSE", "토스 오류 코드가 없습니다"
            );
        }

        String message = errorResponse.getMessage();

        if (message == null || message.isBlank()) {
            message = "토스페이먼츠 요청이 실패했습니다.";
        }

        throw new TossPaymentException(
                statusCode,
                errorResponse.getCode(),
                message
        );

    }

    private String createAuthorization() {

        String secretKey = tossProperties.getSecretKey();

        if (secretKey == null || secretKey.isBlank()) {
            throw new IllegalStateException("토스 시크릿 키가 설정되지 않았습니다");
        }

        String encoded = Base64.getEncoder()
                .encodeToString(
                        (secretKey + ":").getBytes(StandardCharsets.UTF_8)
                );

        return "Basic " + encoded;

    }

    private <T> T executeRequest(Supplier<T> request) {
        try {
            T response = request.get();

            if (response == null) {
                throw new TossPaymentException(null, "TOSS_EMPTY_RESPONSE", "토스 응답 본문이 존재하지 않습니다");
            }

            return response;
        } catch (ResourceAccessException e) {
            throw new TossPaymentException(null, "TOSS_NETWORK_ERROR", "토스와 통신하는 중 오류가 발생했습니다.", e);
        } catch (RestClientException e) {
            throw new TossPaymentException(null, "TOSS_RESPONSE_ERROR", "토스 응답을 처리할 수 없습니다.", e);
        }
    }

    private void validateConfirmRequest(TossConfirmRequest request) {

        if (request == null) {
            throw new IllegalStateException("PG 승인 요청 정보가 필요합니다.");
        }

        validatePaymentKey(request.getPaymentKey());

        if (request.getOrderId() == null
                || request.getOrderId().isBlank()
                || request.getOrderId().length() > 64) {
            throw new IllegalStateException(
                    "PG 승인 요청에 올바른 주문번호가 필요합니다."
            );
        }

        if (request.getAmount() == null
                || request.getAmount() <= 0) {
            throw new IllegalStateException(
                    "PG 승인 요청에 올바른 금액이 필요합니다."
            );
        }


    }

    private void validatePaymentKey(String paymentKey) {
        if (paymentKey == null || paymentKey.isBlank() || paymentKey.length() > 200) {
            throw new IllegalStateException("PG 요청에 올바른 결제 키가 필요합니다.");
        }
    }

    private void validateIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null
                || idempotencyKey.isBlank()
                || idempotencyKey.length() > 300) {
            throw new IllegalStateException(
                    "PG 요청에 올바른 멱등키가 필요합니다."
            );
        }
    }


}
