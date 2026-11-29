package hello.bookshop.payment.service;

import hello.bookshop.common.exception.order.OrderInfoException;
import hello.bookshop.common.exception.product.StockQuantityExceedException;
import hello.bookshop.order.dto.request.OrderCreateRequest;
import hello.bookshop.order.service.OrderService;
import hello.bookshop.payment.client.TossPaymentClient;
import hello.bookshop.payment.dto.request.TossConfirmRequest;
import hello.bookshop.payment.dto.response.PaymentCheckoutResponse;
import hello.bookshop.payment.dto.response.TossConfirmResponse;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.client.HttpClientErrorException;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest
@ActiveProfiles("test")
class PaymentFailureIntegrationTest {

    private static final int INITIAL_STOCK = 5;
    private static final int ORDER_QUANTITY = 1;
    private static final int PRODUCT_PRICE = 10000;


    @Autowired
    private OrderService orderService;

    @Autowired
    private PaymentService paymentService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private TossPaymentClient tossPaymentClient;

    private Long categoryId;
    private Long memberId;
    private Long productId;
    private Long secondProductId;
    private Long cartId;
    private Long cartItemId;

    @BeforeEach
    void setUp() {
        String databaseName = jdbcTemplate.queryForObject(
                "SELECT DATABASE()", String.class
        );

        assertThat(databaseName).as("테스트 전용 DB에서만 실행").isEqualTo("bookshop_test");

        prepareTestData();
    }

    @AfterEach
    void testDown() {
        if (memberId != null) {
            jdbcTemplate.update("""
                DELETE p
                FROM payment p
                JOIN orders o ON p.order_id = o.order_id
                WHERE o.member_id = ?
                """, memberId);

            jdbcTemplate.update("""
                DELETE oi
                FROM order_item oi
                JOIN orders o ON oi.order_id = o.order_id
                WHERE o.member_id = ?
                """, memberId);

            jdbcTemplate.update(
                    "DELETE FROM orders WHERE member_id = ?",
                    memberId
            );
        }

        if (cartId != null) {
            jdbcTemplate.update(
                    "DELETE FROM cart_item WHERE cart_id = ?",
                    cartId
            );

            jdbcTemplate.update(
                    "DELETE FROM cart WHERE cart_id = ?",
                    cartId
            );
        }

        if (secondProductId != null) {
            jdbcTemplate.update(
                    "DELETE FROM product WHERE product_id = ?",
                    secondProductId
            );
        }

        if (productId != null) {
            jdbcTemplate.update(
                    "DELETE FROM product WHERE product_id = ?",
                    productId
            );
        }

        if (categoryId != null) {
            jdbcTemplate.update(
                    "DELETE FROM category WHERE category_id = ?",
                    categoryId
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
    @DisplayName("외부 승인이 거절되면 주문·결제·재고·장바구니가 유지된다.")
    void approvalRejected_DatabaseUnchanged() {
        // given
        PaymentCheckoutResponse checkout = createReadyOrder();

        HttpClientErrorException approvalException = new HttpClientErrorException(HttpStatus.BAD_REQUEST, "테스트용 결제 승인 거절");

        when(tossPaymentClient.confirm(any(TossConfirmRequest.class)))
                .thenThrow(approvalException);

        // when

        assertThatThrownBy(() -> confirmPayment(checkout)).isSameAs(approvalException);

        // then

        assertReadyOrderAndPayment(checkout);

        assertThat(findStock()).isEqualTo(INITIAL_STOCK);
        assertThat(findProductStatus()).isEqualTo("ACTIVE");
        assertThat(countCartItems()).isEqualTo(1);

        verify(tossPaymentClient).confirm(any(TossConfirmRequest.class));
    }

    @Test
    @DisplayName("외부 승인 후 재고 차감이 실패하면 DB와 모의 외부 승인 상태가 어긋난다.")
    void paymentSuccess_stockFail() {
        // given

        PaymentCheckoutResponse checkout = createReadyOrder();

        int updatedCount = jdbcTemplate.update("""
                    UPDATE product
                    SET stock_quantity = 0,
                        status = 'SOLD_OUT',
                        updated_at = NOW()
                    WHERE product_id = ?    
                """, productId);

        assertThat(updatedCount).isEqualTo(1);

        AtomicBoolean externalPaymentApproved = new AtomicBoolean(false);

        when(tossPaymentClient.confirm(any(TossConfirmRequest.class)))
                .thenAnswer(invocation -> {
                    externalPaymentApproved.set(true);
                    return createApprovedResponse(checkout);
                });

        // when

        assertThatThrownBy(() -> confirmPayment(checkout))
                .isInstanceOf(StockQuantityExceedException.class)
                .hasMessage("재고 수량을 초과한 상품이 있습니다.");

        // then

        assertThat(externalPaymentApproved.get())
                .as("외부 승인은 DB 트랜잭션 실패로 취소되지 않는다.")
                .isTrue();

        assertReadyOrderAndPayment(checkout);

        assertThat(findStock()).isZero();
        assertThat(findProductStatus()).isEqualTo("SOLD_OUT");
        assertThat(countCartItems()).isEqualTo(1);


        verify(tossPaymentClient).confirm(any(TossConfirmRequest.class));

    }

    @Test
    @DisplayName("결제 처리 마지막에 실패 시 재고·주문·결제·장바구니 변경이 롤백")
    void cartCleanupFail_rollBack() {
        // given

        secondProductId = createProduct("두 번째 결제 테스트 도서" + UUID.randomUUID());

        Long secondCartItemId = createCartItem(secondProductId);

        PaymentCheckoutResponse checkout = createReadyOrder(List.of(cartItemId, secondCartItemId));

        assertThat(findStock(productId)).isEqualTo(INITIAL_STOCK);
        assertThat(findStock(secondProductId)).isEqualTo(INITIAL_STOCK);
        assertThat(countCartItems()).isEqualTo(2);

        int deletedCount = jdbcTemplate.update(
                "DELETE FROM cart_item WHERE cart_item_id = ?", secondCartItemId
        );

        assertThat(deletedCount).isEqualTo(1);
        assertThat(countCartItems()).isEqualTo(1);

        AtomicBoolean externalPaymentApproved = new AtomicBoolean(false);

        when(tossPaymentClient.confirm(any(TossConfirmRequest.class)))
                .thenAnswer(invocation -> {
                    externalPaymentApproved.set(true);
                    return createApprovedResponse(checkout);
                });

        // when

        assertThatThrownBy(() -> confirmPayment(checkout))
                .isInstanceOf(OrderInfoException.class)
                .hasMessage("주문한 장바구니 삭제에 실패하였습니다.");

        // then

        assertThat(externalPaymentApproved.get())
                .as("외부 승인 성공 후 DB 처리에서 실패한 상황")
                .isTrue();

        // 결제 처리에서 수행한 두 상품의 재고 차감이 롤백된다.
        assertThat(findStock(productId)).isEqualTo(INITIAL_STOCK);
        assertThat(findStock(secondProductId)).isEqualTo(INITIAL_STOCK);

        // PAID로 변경했던 주문·결제와 저장했던 paymentKey가 롤백된다.
        assertReadyOrderAndPayment(checkout);

        // 결제 처리 중 삭제했던 기존 장바구니 상품은 복구된다.
        assertThat(countCartItems()).isEqualTo(1);
        assertThat(countCartItem(cartItemId)).isEqualTo(1);

        // 결제 전에 별도로 삭제한 상품은 복구되지 않는다.
        assertThat(countCartItem(secondCartItemId)).isZero();

    }

    private TossConfirmResponse createApprovedResponse(PaymentCheckoutResponse checkout) {

        TossConfirmResponse response = new TossConfirmResponse();
        response.setPaymentKey(
                "test-payment-key-" + checkout.getOrderId()
        );
        response.setOrderId(checkout.getTossOrderId());
        response.setMethod("카드");
        response.setTotalAmount(checkout.getAmount());
        return response;
    }

    private Integer findStock() {

        return jdbcTemplate.queryForObject(
                "SELECT stock_quantity FROM product WHERE product_id = ?",
                Integer.class,
                productId
        );
    }

    private Integer findStock(Long targetProductId) {
        return jdbcTemplate.queryForObject(
                "SELECT stock_quantity FROM product WHERE product_id = ?",
                Integer.class,
                targetProductId
        );
    }

    private String findProductStatus() {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM product WHERE product_id = ?",
                String.class,
                productId
        );
    }

    private Integer countCartItems() {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM cart_item WHERE cart_id = ?",
                Integer.class,
                cartId
        );
    }
    private Integer countCartItem(Long targetCartItemId) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM cart_item WHERE cart_item_id = ?",
                Integer.class,
                targetCartItemId
        );
    }


    private Long confirmPayment(PaymentCheckoutResponse checkout) {
        return paymentService.confirmPayment(
                memberId,
                "test-payment-key-" + checkout.getOrderId(),
                checkout.getTossOrderId(),
                checkout.getAmount()
        );
    }

    private PaymentCheckoutResponse createReadyOrder() {
        return createReadyOrder(List.of(cartItemId));
    }

    private PaymentCheckoutResponse createReadyOrder(
            List<Long> cartItemIds
    ) {
        OrderCreateRequest request = new OrderCreateRequest();
        request.setCartItemIds(cartItemIds);
        request.setReceiverName("결제 테스트 회원");
        request.setReceiverPhone("010-1234-5678");
        request.setZipcode("12345");
        request.setAddress("서울시 강남구");
        request.setAddressDetail("101호");

        PaymentCheckoutResponse checkout =
                orderService.createReadyCartOrder(memberId, request);

        int expectedAmount =
                PRODUCT_PRICE * ORDER_QUANTITY * cartItemIds.size();

        assertThat(checkout.getAmount()).isEqualTo(expectedAmount);
        assertReadyOrderAndPayment(checkout);

        return checkout;
    }


    private Long createProduct(String productName) {
        return insertAndReturnId("""
                INSERT INTO product (
                    category_id,
                    name,
                    author,
                    publisher,
                    price,
                    stock_quantity,
                    description,
                    status,
                    created_by,
                    updated_by,
                    created_at,
                    updated_at
                ) VALUES (
                    ?, ?, '테스터', '테스트출판사',
                    ?, ?, '결제 실패 재현용 상품',
                    'ACTIVE', ?, ?, NOW(), NOW()
                )
                """,
                categoryId,
                productName,
                PRODUCT_PRICE,
                INITIAL_STOCK,
                memberId,
                memberId
        );
    }

    private Long createCartItem(Long targetProductId) {
        return insertAndReturnId("""
                INSERT INTO cart_item (
                    cart_id,
                    product_id,
                    quantity,
                    created_at,
                    updated_at
                ) VALUES (
                    ?, ?, ?, NOW(), NOW()
                )
                """,
                cartId,
                targetProductId,
                ORDER_QUANTITY
        );
    }


    private void assertReadyOrderAndPayment(PaymentCheckoutResponse checkout) {

        String orderStatus = jdbcTemplate.queryForObject(
                "SELECT order_status FROM orders WHERE order_id = ?", String.class, checkout.getOrderId()
        );

        String paymentStatus = jdbcTemplate.queryForObject(
                "SELECT payment_status FROM payment WHERE toss_order_id = ?",
                String.class,
                checkout.getTossOrderId()
        );

        String paymentKey = jdbcTemplate.queryForObject(
                "SELECT payment_key FROM payment WHERE toss_order_id = ?",
                String.class,
                checkout.getTossOrderId()
        );

        assertThat(orderStatus).isEqualTo("READY");
        assertThat(paymentStatus).isEqualTo("READY");
        assertThat(paymentKey).isNull();

    }


    private void prepareTestData() {
        String suffix = UUID.randomUUID()
                .toString()
                .replace("-", "")
                .substring(0, 12);

        categoryId = insertAndReturnId("""
                INSERT INTO category (
                    parent_id,
                    category_name,
                    category_status,
                    created_at,
                    updated_at
                ) VALUES (
                    NULL, ?, 'ACTIVE', NOW(), NOW()
                )
                """,
                "결제 테스트 " + suffix
        );

        memberId = insertAndReturnId("""
                INSERT INTO member (
                    login_id,
                    password,
                    name,
                    email,
                    phone,
                    zipcode,
                    address,
                    address_detail,
                    member_type,
                    created_at,
                    updated_at
                ) VALUES (
                    ?, 'test-password', '결제 테스트 회원', ?,
                    '010-1234-5678', '12345',
                    '서울시 강남구', '101호',
                    'USER', NOW(), NOW()
                )
                """,
                "payit_" + suffix,
                suffix + "@t.test"
        );

        productId = insertAndReturnId("""
                INSERT INTO product (
                    category_id,
                    name,
                    author,
                    publisher,
                    price,
                    stock_quantity,
                    description,
                    status,
                    created_by,
                    updated_by,
                    created_at,
                    updated_at
                ) VALUES (
                    ?, ?, '테스터', '테스트출판사',
                    ?, ?, '결제 실패 재현용 상품',
                    'ACTIVE', ?, ?, NOW(), NOW()
                )
                """,
                categoryId,
                "결제 테스트 도서 " + suffix,
                PRODUCT_PRICE,
                INITIAL_STOCK,
                memberId,
                memberId
        );

        cartId = insertAndReturnId("""
                INSERT INTO cart (
                    member_id,
                    created_at,
                    updated_at
                ) VALUES (
                    ?, NOW(), NOW()
                )
                """,
                memberId
        );

        cartItemId = insertAndReturnId("""
                INSERT INTO cart_item (
                    cart_id,
                    product_id,
                    quantity,
                    created_at,
                    updated_at
                ) VALUES (
                    ?, ?, ?, NOW(), NOW()
                )
                """,
                cartId,
                productId,
                ORDER_QUANTITY
        );
    }

    private Long insertAndReturnId(String sql, Object... argument) {

        GeneratedKeyHolder keyHolder = new GeneratedKeyHolder();

        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);

            for (int i = 0; i < argument.length; i++) {
                statement.setObject(i + 1, argument[i]);
            }

            return statement;
        }, keyHolder);


        return Objects.requireNonNull(
                keyHolder.getKey(), "테스트 데이터의 자동 생성 ID를 가져오지 못했습니다."
        ).longValue();
    }

}
