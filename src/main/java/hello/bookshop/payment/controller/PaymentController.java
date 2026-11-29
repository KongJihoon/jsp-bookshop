package hello.bookshop.payment.controller;

import hello.bookshop.common.exception.CustomException;
import hello.bookshop.common.session.SessionConst;
import hello.bookshop.member.dto.response.SessionMemberDto;
import hello.bookshop.payment.service.PaymentService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.SessionAttribute;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequiredArgsConstructor
@RequestMapping("/payments/toss")
public class PaymentController {

    private final PaymentService paymentService;

    @GetMapping("/success")
    public String success(
            @RequestParam String paymentKey,
            @RequestParam String orderId,
            @RequestParam Integer amount,
            @SessionAttribute(SessionConst.LOGIN_MEMBER)
            SessionMemberDto loginMember,
            RedirectAttributes redirectAttributes
    ) {

        try {
            Long savedOrderId = paymentService.confirmPayment(
                    loginMember.getMemberId(),
                    paymentKey,
                    orderId,
                    amount
            );

            return "redirect:/orders/" + savedOrderId + "/complete";


        } catch (CustomException e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());

            return "redirect:/cart";
        }

    }

    @GetMapping("/fail")
    public String fail(
            @RequestParam(required = false) String orderId,
            @RequestParam(required = false) String message,
            @SessionAttribute(SessionConst.LOGIN_MEMBER)
            SessionMemberDto loginMember,
            RedirectAttributes redirectAttributes
    ) {

        try {
            if (orderId != null && !orderId.isBlank()) {
                Long savedOrderId = paymentService.failPayment(loginMember.getMemberId(), orderId, message);

                if (savedOrderId != null) {
                    return "redirect:/orders/" + savedOrderId + "/complete";
                }
            }

            redirectAttributes.addFlashAttribute("errorMessage", "결제가 완료되지 않았습니다. 주문 내역을 확인해주세요.");
            return "redirect:/cart";
        } catch (CustomException e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());


            return "redirect:/cart";
        }


    }

}
