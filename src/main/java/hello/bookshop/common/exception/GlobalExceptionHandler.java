package hello.bookshop.common.exception;

import hello.bookshop.common.exception.admin.AdminLoginFailedException;
import hello.bookshop.common.exception.category.NotFoundCategoryException;
import hello.bookshop.common.exception.member.DuplicateMemberException;
import hello.bookshop.common.exception.member.MemberLoginFailedException;
import hello.bookshop.common.exception.member.MemberNotFoundException;
import hello.bookshop.common.exception.member.NotLoginMemberException;
import hello.bookshop.common.exception.payment.TossPaymentException;
import hello.bookshop.common.exception.product.AdminProductNotFoundException;
import hello.bookshop.common.exception.product.ProductNotFoundException;
import hello.bookshop.common.exception.product.StockQuantityExceedException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@ControllerAdvice
@Slf4j
public class GlobalExceptionHandler {

    /** 회원가입 중복 예외 처리 */
    @ExceptionHandler(DuplicateMemberException.class)
    public String handleDuplicateException(DuplicateMemberException e, Model model) {

        log.warn("회원가입 중복 발생 = {}", e.getMessage());
        model.addAttribute("errorMessage", e.getMessage());

        return "member/signup"; // 회원가입 폼으로 돌아가며 에러메시지

    }
    /**  로그인 실패 예외 처리 */
    @ExceptionHandler(MemberLoginFailedException.class)
    public String handleLoginFailedException(MemberLoginFailedException e, Model model) {

        log.warn("로그인 실패 발생 = {}", e.getMessage());

        model.addAttribute("errorMessage", e.getMessage());

        return "member/loginForm";
    }


    /**  비로그인 유저 예외 처리 */
    @ExceptionHandler(NotLoginMemberException.class)
    public String handleNotLoginMemberException(NotLoginMemberException e, Model model) {
        log.warn("비 로그인 유저 접근 = {}", e.getMessage());
        model.addAttribute("errorMessage", e.getMessage());

        return "member/loginForm";
    }

    /**
     * 관리자 로그인 실패 예외 처리
     */

    @ExceptionHandler(AdminLoginFailedException.class)
    public String handleAdminLoginFailedException(AdminLoginFailedException e, Model model) {

        log.warn("관리자 로그인 실패 발생 = {}", e.getMessage());

        model.addAttribute("errorMessage", e.getMessage());

        return "admin/login";

    }

    /** 사용자 조회 실패 예외 처리 */
    @ExceptionHandler(MemberNotFoundException.class)
    public String handleMemberNotFoundException(MemberNotFoundException e, Model model) {

        log.warn("사용자 조회 실패 발생 = {}", e.getMessage());

        model.addAttribute("errorMessage", e.getMessage());

        return "common/error/notFound";
    }

    /** 이미지 용량 초과 예외 처리 */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public String handleMaxUploadSizeExceededException(
            MaxUploadSizeExceededException e,
            RedirectAttributes redirectAttributes
    ) {

        redirectAttributes.addFlashAttribute(
                "errorMessage",
                "파일 크기가 너무 큽니다."
        );

        return "redirect:/admin/product/add";
    }

    @ExceptionHandler(AdminProductNotFoundException.class)
    public String handleAdminProductNotFoundException(AdminProductNotFoundException e, RedirectAttributes redirectAttributes) {
        log.warn("관리자 상품 조회 실패 발생 = {}", e.getMessage());

        redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());

        return "redirect:/admin/product/list";
    }

    @ExceptionHandler(ProductNotFoundException.class)
    public String handleProductNotFoundException(ProductNotFoundException e, RedirectAttributes redirectAttributes) {
        log.warn("상품 조회 실패 발생 = {}", e.getMessage());

        redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());

        return "redirect:/products";
    }

    @ExceptionHandler(StockQuantityExceedException.class)
    public String handleStockQuantityExceedException(StockQuantityExceedException e, RedirectAttributes redirectAttributes) {
        redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());

        return "redirect:/products";
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public String handleIllegalArgumentException(IllegalArgumentException e, RedirectAttributes redirectAttributes) {
        redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());

        return "redirect:/products";
    }

    @ExceptionHandler(TossPaymentException.class)
    public ModelAndView handleTossPaymentException(TossPaymentException e) {

        log.warn(
                "PG 요청 오류. HTTP 상태={}, 오류 코드={}",
                e.getStatusCode(),
                e.getErrorCode(),
                e
        );

        ModelAndView mav =
                new ModelAndView("common/error/paymentError");

        if ("TOSS_NETWORK_ERROR".equals(e.getErrorCode())) {
            mav.setStatus(HttpStatus.SERVICE_UNAVAILABLE);
        } else {
            mav.setStatus(HttpStatus.BAD_GATEWAY);
        }

        mav.addObject("errorCode", "PAYMENT_CHECK_REQUIRED");
        mav.addObject(
                "errorMessage",
                "결제 처리 중 문제가 발생해 결과 확인이 필요합니다."
        );

        return mav;

    }




    /**     * 예상치 못한 예외 처리     */
    @ExceptionHandler(Exception.class)
    public ModelAndView handleGeneralException(Exception e) {
        log.error("Unexpected Exception: ", e);

        ModelAndView mav = new ModelAndView("common/error/systemError");
        mav.addObject("errorMessage", "시스템 오류가 발생했습니다.");
        mav.addObject("errorCode", "SYSTEM_ERROR");

        return mav;
    }

}
