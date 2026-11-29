package com.ibrhalil.forgesys.service.mail;

import lombok.extern.slf4j.Slf4j;
import jakarta.annotation.PostConstruct;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Component;

/**
 * {@code dev} {@link MailSender} while no mail password is configured ({@link MailSenderSelection}, K-53 /
 * K-62 amend 6): logs the message incl. the raw-token URL (dev-only convenience). Add the password
 * ({@code MAIL_PASSWORD} in the root {@code .env}, or {@code infra/secrets/spring/mail/password}) to send real mail instead.
 */
@Slf4j
@Component
@Conditional(MailSenderSelection.Log.class)
public class LogMailSender implements MailSender {

    @PostConstruct
    void announce() {
        log.info("Mail: LOG ONLY (dev, no mail password) — set MAIL_PASSWORD in the root .env and restart to send real mail");
    }

    @Override
    public MailChannel channel() {
        return MailChannel.LOG;
    }

    @Override
    public void send(MailMessage message) {
        log.info("[DEV MAIL] to='{}' template={} actionUrl={}",
                message.recipient(), message.template(), message.actionUrl());
    }
}
