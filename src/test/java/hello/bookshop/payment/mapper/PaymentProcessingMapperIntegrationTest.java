package hello.bookshop.payment.mapper;

import hello.bookshop.member.domain.Member;
import hello.bookshop.member.mapper.MemberMapper;
import hello.bookshop.order.domain.Order;
import hello.bookshop.order.mapper.OrderMapper;
import hello.bookshop.payment.domain.Payment;
import hello.bookshop.payment.type.PaymentStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class PaymentProcessingMapperIntegrationTest {

    private static final int AMOUNT = 10000;

    @Autowired
    private MemberMapper memberMapper;

    @Autowired
    private OrderMapper orderMapper;

    @Autowired
    private PaymentMapper paymentMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Long memberId;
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
                "pstate_" + suffix,
                "test-password",
                "결제 상태 테스트",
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
                "결제 상태 테스트",
                "010-1234-5678",
                "12345",
                "서울시 강남구",
                "101호",
                AMOUNT
        );

        orderMapper.saveOrder(order);

        String tossOrderId =
                "BOOKSHOP-STATE-" + order.getOrderId() + "-" + suffix;

        payment = Payment.ready(
                order.getOrderId(),
                tossOrderId,
                AMOUNT
        );

        paymentMapper.save(payment);

        paymentKey = "test-payment-key-" + suffix;
    }

    @Test
    @DisplayName("처리 시작 시 PROCESSING으로 변경하고 기존 멱등성 키 유지")
    void startProcessing_success() {
        // given

        String fallbackApprovalKey = UUID.randomUUID().toString();
        String fallbackCancelKey = UUID.randomUUID().toString();


        // when

        int updatedCount = paymentMapper.startProcessing(
                payment.getPaymentId(),
                memberId,
                paymentKey,
                AMOUNT,
                fallbackApprovalKey,
                fallbackCancelKey
        );

        // then


        assertThat(updatedCount).isEqualTo(1);

        Payment saved = findPayment();

        assertThat(saved.getPaymentStatus()).isEqualTo(PaymentStatus.PROCESSING);
        assertThat(saved.getPaymentKey()).isEqualTo(paymentKey);
        assertThat(saved.getProcessingStartedAt()).isNotNull();
        assertThat(saved.getApprovalIdempotencyKey()).isEqualTo(payment.getApprovalIdempotencyKey());
        assertThat(saved.getCancelIdempotencyKey()).isEqualTo(payment.getCancelIdempotencyKey());


    }

    @Test
    @DisplayName("이미 처리 중인 결제를 다시 시작해도 상태와 결제 키를 덮어쓰지 않는다.")
    void startProcessing_doNotOverwrite() {
        // given

        int firstUpdatedCount = startProcessing(memberId, AMOUNT);

        assertThat(firstUpdatedCount).isEqualTo(1);

        String anotherPaymentKey = "another_" + UUID.randomUUID();

        // when

        int repeatedUpdatedCount = startProcessing(memberId, AMOUNT);

        int anotherUpdatedCount = paymentMapper.startProcessing(
                payment.getPaymentId(),
                memberId,
                anotherPaymentKey,
                AMOUNT,
                UUID.randomUUID().toString(),
                UUID.randomUUID().toString()
        );

        // then

        assertThat(repeatedUpdatedCount).isZero();
        assertThat(anotherUpdatedCount).isZero();

        Payment saved = findPayment();

        assertThat(saved.getPaymentStatus())
                .isEqualTo(PaymentStatus.PROCESSING);
        assertThat(saved.getPaymentKey()).isEqualTo(paymentKey);
        assertThat(saved.getApprovalIdempotencyKey())
                .isEqualTo(payment.getApprovalIdempotencyKey());
        assertThat(saved.getCancelIdempotencyKey())
                .isEqualTo(payment.getCancelIdempotencyKey());

    }

    @Test
    @DisplayName("다른 회원은 결제를 조회하거나 처리 시작할 수 없다.")
    void startProcessing_otherMember_reject() {
        // given

        Long anotherMemberId = memberId + 1L;

        // when

        int updatedCount = startProcessing(anotherMemberId, AMOUNT);

        // then

        assertThat(updatedCount).isZero();
        assertThat(
                paymentMapper.findByTossOrderIdAndMemberId(
                        payment.getTossOrderId(),
                        anotherMemberId
                )
        ).isEmpty();

        Payment saved = findPayment();

        assertThat(saved.getPaymentStatus())
                .isEqualTo(PaymentStatus.READY);
        assertThat(saved.getPaymentKey()).isNull();
        assertThat(saved.getProcessingStartedAt()).isNull();


    }

    @Test
    @DisplayName("결제 금액이 다르면 처리 시작 상태로 변경되지 않는다")
    void startProcessing_amountMismatch_rejected() {
        // given
        int differentAmount = AMOUNT + 1000;

        // when
        int updatedCount = startProcessing(memberId, differentAmount);

        // then
        assertThat(updatedCount).isZero();

        Payment saved = findPayment();

        assertThat(saved.getPaymentStatus())
                .isEqualTo(PaymentStatus.READY);
        assertThat(saved.getPaymentKey()).isNull();
        assertThat(saved.getAmount()).isEqualTo(AMOUNT);
        assertThat(saved.getProcessingStartedAt()).isNull();
    }

    private int startProcessing(Long memberId, int amount) {
        return paymentMapper.startProcessing(
                payment.getPaymentId(),
                memberId,
                paymentKey,
                amount,
                payment.getApprovalIdempotencyKey(),
                payment.getCancelIdempotencyKey()
        );
    }

    private Payment findPayment() {
        return paymentMapper.findByTossOrderIdAndMemberId(
                payment.getTossOrderId(),
                memberId
        ).orElseThrow();
    }

}
