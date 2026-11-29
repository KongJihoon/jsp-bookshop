package hello.bookshop.payment.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import hello.bookshop.common.exception.payment.TossPaymentException;
import hello.bookshop.payment.config.TossProperties;
import hello.bookshop.payment.dto.request.TossCancelRequest;
import hello.bookshop.payment.dto.request.TossConfirmRequest;
import hello.bookshop.payment.dto.response.TossPaymentResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class TossPaymentClientTest {

    private static final String API_URL = "https://toss.test";
    private static final String SECRET_KEY = "test_sk_client_test";
    private static final String PAYMENT_KEY = "test-payment-key";
    private static final String ORDER_ID = "BOOKSHOP-TEST-1";
    private static final int AMOUNT = 10000;
    private static final String APPROVAL_KEY = "approval-key-test";
    private static final String CANCEL_KEY = "cancel-key-test";

    private static final String APPROVED_RESPONSE = """
            {
              "paymentKey": "test-payment-key",
              "orderId": "BOOKSHOP-TEST-1",
              "status": "DONE",
              "method": "카드",
              "totalAmount": 10000,
              "balanceAmount": 10000
            }
            """;

    private static final String CANCELED_RESPONSE = """
            {
              "paymentKey": "test-payment-key",
              "orderId": "BOOKSHOP-TEST-1",
              "status": "CANCELED",
              "method": "카드",
              "totalAmount": 10000,
              "balanceAmount": 0
            }
            """;

    private TossPaymentClient tossPaymentClient;
    private MockRestServiceServer server;
    private String authorization;

    @BeforeEach
    void setUp() {
        TossProperties tossProperties = new TossProperties();

        tossProperties.setSecretKey(SECRET_KEY);
        tossProperties.setApiUrl(API_URL);
        tossProperties.setConfirmUrl(
                API_URL + "/v1/payments/confirm"
        );

        RestClient.Builder builder = RestClient.builder().baseUrl(API_URL);

        server = MockRestServiceServer.bindTo(builder).build();

        tossPaymentClient = new TossPaymentClient(tossProperties, builder.build(), new ObjectMapper());

        authorization = "Basic " + Base64.getEncoder()
                .encodeToString(
                        (SECRET_KEY + ":").getBytes(StandardCharsets.UTF_8)
                );
    }

    @AfterEach
    void tearDown() {
        server.verify();
    }

    @Test
    @DisplayName("승인 요청 시 인증·멱등키·결제 정보를 전달")
    void confirm_success() {
        // given

        server.expect(
                requestTo(API_URL + "/v1/payments/" + PAYMENT_KEY)
        )
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, authorization))
                .andRespond(withSuccess(APPROVED_RESPONSE, MediaType.APPLICATION_JSON));

        // when

        TossPaymentResponse response = tossPaymentClient.findPayment(PAYMENT_KEY);

        // then

        assertThat(response.getPaymentKey()).isEqualTo(PAYMENT_KEY);
        assertThat(response.getOrderId()).isEqualTo(ORDER_ID);
        assertThat(response.getStatus()).isEqualTo("DONE");

    }

    @Test
    @DisplayName("취소 사유와 취소용 멱등키로 전액 취소를 요청")
    void cancelPayment_success() {
        // given

        server.expect(
                        requestTo(
                                API_URL
                                        + "/v1/payments/"
                                        + PAYMENT_KEY
                                        + "/cancel"
                        )
                )
                .andExpect(method(HttpMethod.POST))
                .andExpect(
                        header(HttpHeaders.AUTHORIZATION, authorization)
                )
                .andExpect(
                        header("Idempotency-Key", CANCEL_KEY)
                )
                .andExpect(content().json("""
                        {
                          "cancelReason": "재고 부족으로 주문 확정 실패"
                        }
                        """))
                .andRespond(
                        withSuccess(
                                CANCELED_RESPONSE,
                                MediaType.APPLICATION_JSON
                        )
                );

        // when
        TossPaymentResponse response =
                tossPaymentClient.cancelPayment(
                        PAYMENT_KEY,
                        new TossCancelRequest(
                                "재고 부족으로 주문 확정 실패"
                        ),
                        CANCEL_KEY
                );

        // then
        assertThat(response.getPaymentKey()).isEqualTo(PAYMENT_KEY);
        assertThat(response.getStatus()).isEqualTo("CANCELED");
        assertThat(response.getBalanceAmount()).isZero();

    }

    @Test
    @DisplayName("PG 오류 응답의 HTTP 상태·오류 코드·메시지를 전달")
    void confirm_fail() {
        // given
        server.expect(
                        requestTo(API_URL + "/v1/payments/confirm")
                )
                .andRespond(
                        withStatus(HttpStatus.BAD_REQUEST)
                                .contentType(MediaType.APPLICATION_JSON)
                                .body("""
                                        {
                                          "code": "REJECT_CARD_COMPANY",
                                          "message": "카드사 승인 거절"
                                        }
                                        """)
                );

        // when
        TossPaymentException exception = assertThrows(
                TossPaymentException.class,
                () -> tossPaymentClient.confirm(
                        createConfirmRequest(),
                        APPROVAL_KEY
                )
        );

        // then
        assertThat(exception.getStatusCode()).isEqualTo(400);
        assertThat(exception.getErrorCode())
                .isEqualTo("REJECT_CARD_COMPANY");
        assertThat(exception.getMessage())
                .isEqualTo("카드사 승인 거절");
    }

    @Test
    @DisplayName("타임아웃 발생 시 통신 오류 코드와 원인 예외를 전달한다")
    void confirm_timeout() {
        // given
        server.expect(
                        requestTo(API_URL + "/v1/payments/confirm")
                )
                .andRespond(
                        withException(
                                new SocketTimeoutException(
                                        "테스트용 응답 타임아웃"
                                )
                        )
                );

        // when
        TossPaymentException exception = assertThrows(
                TossPaymentException.class,
                () -> tossPaymentClient.confirm(
                        createConfirmRequest(),
                        APPROVAL_KEY
                )
        );

        // then
        assertThat(exception.getStatusCode()).isNull();
        assertThat(exception.getErrorCode())
                .isEqualTo("TOSS_NETWORK_ERROR");
        assertThat(exception)
                .hasRootCauseInstanceOf(SocketTimeoutException.class);
    }

    private TossConfirmRequest createConfirmRequest() {
        return new TossConfirmRequest(
                PAYMENT_KEY, ORDER_ID, AMOUNT
        );
    }
}