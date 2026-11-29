package com.ibrhalil.forgesys.service.mail;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Conditional;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import jakarta.annotation.PostConstruct;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;

/**
 * {@link MailSender} for {@code prod}, the explicit {@code smtp} companion profile and {@code dev}
 * once a mail password is configured ({@link MailSenderSelection}, K-53 / K-62 amend 6) — real SMTP via
 * {@code JavaMailSender} (provider-agnostic: anything that speaks
 * {@code spring.mail.*}). Fail-fast at startup when {@code spring.mail.host}
 * is unset, fail-loud on send errors (the caller's tx rolls back — a silently
 * lost signup/reset link is far worse). Recipients are intentionally NOT
 * logged (PII).
 */
@Slf4j
@Component
@Conditional(MailSenderSelection.Smtp.class)
public class SmtpMailSender implements MailSender {

    private final JavaMailSender javaMailSender;
    private final MailTemplateRenderer renderer;
    private final MailProperties properties;

    @Value("${spring.mail.host:}")
    private String mailHost;

    @Value("${spring.mail.port:}")
    private String mailPort;

    @SuppressWarnings("SpringJavaInjectionPointsAutowiringInspection") // JavaMailSender comes from Boot's MailSenderAutoConfiguration
    public SmtpMailSender(JavaMailSender javaMailSender, MailTemplateRenderer renderer, MailProperties properties) {
        this.javaMailSender = javaMailSender;
        this.renderer = renderer;
        this.properties = properties;
    }

    @PostConstruct
    void verifyConfigured() {
        if (mailHost == null || mailHost.isBlank()) {
            throw new IllegalStateException(
                    "SmtpMailSender requires spring.mail.host — set the MAIL_HOST env var");
        }
        log.info("Mail: real SMTP via {}:{}", mailHost, mailPort);
    }

    @Override
    public MailChannel channel() {
        return MailChannel.SMTP;
    }

    @Override
    public void send(MailMessage message) {
        MailTemplateRenderer.RenderedMail rendered = renderer.render(message);
        try {
            MimeMessage mime = javaMailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(mime, "UTF-8");
            helper.setFrom(properties.effectiveFrom());
            helper.setTo(message.recipient());
            helper.setSubject(rendered.subject());
            helper.setText(rendered.bodyHtml(), true);
            javaMailSender.send(mime);
            log.info("Mail sent: template={}", message.template());
        } catch (MessagingException | MailException e) {
            log.error("Mail send failed: template={}", message.template(), e);
            throw new IllegalStateException("Mail send failed for template " + message.template(), e);
        }
    }
}
