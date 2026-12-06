package com.sndbx.notification.service;

import com.sndbx.order.events.OrderEvent;
import com.sndbx.order.events.OrderEventType;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;

@Service
@RequiredArgsConstructor
public class EmailSender {

    private final JavaMailSender mailSender;
    private final SpringTemplateEngine templateEngine;

    @Value("${app.mail.from}")
    private String from;

    public void send(OrderEvent event) throws MessagingException {
        MailText text = textFor(event.getType());

        Context context = new Context();
        context.setVariable("event", event);
        context.setVariable("title", text.title());
        context.setVariable("message", text.message());
        context.setVariable("accent", text.accent());
        String html = templateEngine.process("mail/order-status", context);

        MimeMessage mail = mailSender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(mail, "UTF-8");
        helper.setFrom(from);
        helper.setTo(event.getCustomerEmail());
        helper.setSubject(text.subject());
        helper.setText(html, true);
        mailSender.send(mail);
    }

    private MailText textFor(OrderEventType type) {
        return switch (type) {
            case ORDER_PAID -> new MailText("Заказ оплачен", "Заказ оплачен",
                    "Мы получили оплату вашего заказа и уже начали его собирать.", "#2e7d5b");
            case ORDER_SHIPPED -> new MailText("Заказ отправлен", "Заказ отправлен",
                    "Ваш заказ передан в доставку.", "#3b5bdb");
            case ORDER_RETURNED -> new MailText("Возврат подтверждён", "Возврат подтверждён",
                    "Мы подтвердили возврат по вашему заказу.", "#b8893b");
            case ORDER_RETURN_REJECTED -> new MailText("Возврат отклонён", "Возврат отклонён",
                    "К сожалению, мы не можем принять возврат по этому заказу.", "#c0392b");
            default -> throw new IllegalArgumentException("No mail for event type: " + type);
        };
    }

    private record MailText(String subject, String title, String message, String accent) {
    }
}
