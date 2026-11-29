package hello.bookshop.payment.service;

import hello.bookshop.common.exception.order.OrderInfoException;
import hello.bookshop.member.domain.Member;
import hello.bookshop.member.mapper.MemberMapper;
import hello.bookshop.order.domain.Order;
import hello.bookshop.order.mapper.OrderMapper;
import hello.bookshop.payment.domain.Payment;
import hello.bookshop.payment.dto.response.PaymentProcessingStartResponse;
import hello.bookshop.payment.mapper.PaymentMapper;
import hello.bookshop.payment.type.PaymentStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class PaymentTransactionServiceIntegrationTest {

    private static final int AMOUNT = 10000;

    @Autowired
    private PaymentTransactionService paymentTransactionService;

    @Autowired
    private MemberMapper memberMapper;

    @Autowired
    private OrderMapper orderMapper;

    @Autowired
    private PaymentMapper paymentMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Long memberId;
    private Long orderId;
    private Payment payment;
    private String paymentKey;

    @BeforeEach
    void setUp() {
        String databaseName = jdbcTemplate.queryForObject(
                "SELECT DATABASE()",
                String.class
        );

        assertThat(databaseName).isEqualTo("bookshop_test");

        String suffix = UUID.randomUUID()
                .toString()
                .replace("-", "")
                .substring(0, 12);

        Member member = Member.signUp(
                "ptx_" + suffix,
                "test-password",
                "결제 트랜잭션 테스트",
                suffix + "@t.test",
                "010-1234-5678",
                "12345",
                "서울시 강남구",
                "101호"
        );

        memberMapper.save(member);
        memberId = member.getMemberId();

        Order order = Order.create(
                memberId,
                "결제 트랜잭션 테스트",
                "010-1234-5678",
                "12345",
                "서울시 강남구",
                "101호",
                AMOUNT
        );

        orderMapper.saveOrder(order);
        orderId = order.getOrderId();

        payment = Payment.ready(
                orderId,
                "BOOKSHOP-TX-" + orderId + "-" + suffix,
                AMOUNT
        );

        paymentMapper.save(payment);

        paymentKey = "test-payment-key-" + suffix;
    }

    @AfterEach
    void testDown() {
        if (orderId != null) {
            jdbcTemplate.update(
                    "DELETE FROM payment WHERE order_id = ?",
                    orderId
            );

            jdbcTemplate.update(
                    "DELETE FROM orders WHERE order_id = ?",
                    orderId
            );
        }

        if (memberId != null) {
            jdbcTemplate.update(
                    "DELETE FROM member WHERE member_id = ?",
                    memberId
            );
        }
    }

    @Test
    @DisplayName("처리 시작 서비스가 종료되면 PROCESSING 상태가 커밋된다")
    void startProcessing_success() {
        // given
        assertThat(
                TransactionSynchronizationManager
                        .isActualTransactionActive()
        ).isFalse();

        // when
        PaymentProcessingStartResponse response =
                startProcessing(memberId, AMOUNT);

        // then
        assertThat(response.isNewlyStarted()).isTrue();

        assertThat(
                TransactionSynchronizationManager
                        .isActualTransactionActive()
        ).isFalse();

        Payment saved = findPayment();

        assertThat(saved.getPaymentStatus())
                .isEqualTo(PaymentStatus.PROCESSING);
        assertThat(saved.getPaymentKey()).isEqualTo(paymentKey);
        assertThat(saved.getProcessingStartedAt()).isNotNull();

        assertThat(saved.getApprovalIdempotencyKey())
                .isEqualTo(payment.getApprovalIdempotencyKey());
        assertThat(saved.getCancelIdempotencyKey())
                .isEqualTo(payment.getCancelIdempotencyKey());

        String orderStatus = jdbcTemplate.queryForObject(
                "SELECT order_status FROM orders WHERE order_id = ?",
                String.class,
                orderId
        );

        assertThat(orderStatus).isEqualTo("READY");
    }

    @Test
    @DisplayName("같은 결제 재요청 시 처리 시작을 중복 실행하지 않는다")
    void startProcessing_duplicate() {
        // given
        PaymentProcessingStartResponse firstResponse =
                startProcessing(memberId, AMOUNT);

        assertThat(firstResponse.isNewlyStarted()).isTrue();

        // when
        PaymentProcessingStartResponse secondResponse =
                startProcessing(memberId, AMOUNT);

        // then
        assertThat(secondResponse.isNewlyStarted()).isFalse();

        assertThat(secondResponse.getPayment().getPaymentStatus())
                .isEqualTo(PaymentStatus.PROCESSING);

        Payment saved = findPayment();

        assertThat(saved.getPaymentKey()).isEqualTo(paymentKey);

        assertThat(saved.getProcessingStartedAt())
                .isEqualTo(
                        firstResponse.getPayment().getProcessingStartedAt()
                );

        assertThat(saved.getApprovalIdempotencyKey())
                .isEqualTo(payment.getApprovalIdempotencyKey());
        assertThat(saved.getCancelIdempotencyKey())
                .isEqualTo(payment.getCancelIdempotencyKey());
    }

    @Test
    @DisplayName("기존 멱등키가 없는 결제는 키를 생성하고 재요청에서도 유지한다")
    void startProcessing_createKeys() {
        // given
        int updatedCount = jdbcTemplate.update("""
                UPDATE payment
                SET approval_idempotency_key = NULL,
                    cancel_idempotency_key = NULL
                WHERE payment_id = ?
                """, payment.getPaymentId());

        assertThat(updatedCount).isEqualTo(1);

        Payment beforeProcessing = findPayment();

        assertThat(beforeProcessing.getApprovalIdempotencyKey())
                .isNull();
        assertThat(beforeProcessing.getCancelIdempotencyKey())
                .isNull();

        // when
        PaymentProcessingStartResponse firstResponse =
                startProcessing(memberId, AMOUNT);

        PaymentProcessingStartResponse secondResponse =
                startProcessing(memberId, AMOUNT);

        // then
        assertThat(firstResponse.isNewlyStarted()).isTrue();
        assertThat(secondResponse.isNewlyStarted()).isFalse();

        Payment saved = findPayment();

        assertThat(saved.getApprovalIdempotencyKey()).isNotBlank();
        assertThat(saved.getCancelIdempotencyKey()).isNotBlank();

        assertThat(saved.getApprovalIdempotencyKey())
                .isEqualTo(
                        firstResponse.getPayment().getApprovalIdempotencyKey()
                );
        assertThat(saved.getApprovalIdempotencyKey())
                .isEqualTo(
                        secondResponse.getPayment().getApprovalIdempotencyKey()
                );

        assertThat(saved.getCancelIdempotencyKey())
                .isEqualTo(
                        firstResponse.getPayment().getCancelIdempotencyKey()
                );
        assertThat(saved.getCancelIdempotencyKey())
                .isEqualTo(
                        secondResponse.getPayment().getCancelIdempotencyKey()
                );
    }

    @Test
    @DisplayName("결제 금액이 다르면 예외가 발생하고 READY 상태가 유지된다")
    void startProcessing_fail_amountMismatch() {
        // given
        int differentAmount = AMOUNT + 1000;

        // when
        assertThatThrownBy(
                () -> startProcessing(memberId, differentAmount)
        ).isInstanceOf(OrderInfoException.class)
                .hasMessage("결제 금액이 일치하지 않습니다.");

        // then
        assertReadyPayment();
    }

    @Test
    @DisplayName("주문 소유자가 아닌 회원이 결제 처리를 요청하면 차단한다")
    void startProcessing_otherMember() {
        // given
        Long otherMemberId = memberId + 1L;

        // when
        assertThatThrownBy(
                () -> startProcessing(otherMemberId, AMOUNT)
        ).isInstanceOf(OrderInfoException.class)
                .hasMessage("결제 정보를 찾을 수 없습니다.");

        // then
        assertReadyPayment();
    }

    private PaymentProcessingStartResponse startProcessing(
            Long requestMemberId,
            int amount
    ) {
        return paymentTransactionService.startProcessing(
                requestMemberId,
                paymentKey,
                payment.getTossOrderId(),
                amount
        );
    }

    private Payment findPayment() {
        return paymentMapper.findByTossOrderIdAndMemberId(
                payment.getTossOrderId(),
                memberId
        ).orElseThrow();
    }

    private void assertReadyPayment() {
        Payment saved = findPayment();

        assertThat(saved.getPaymentStatus())
                .isEqualTo(PaymentStatus.READY);
        assertThat(saved.getPaymentKey()).isNull();
        assertThat(saved.getProcessingStartedAt()).isNull();
    }
}