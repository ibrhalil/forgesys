package com.ibrhalil.forgesys.service.mail;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.util.StringUtils;

/**
 * Which {@link MailSender} a profile gets (K-53, K-62 amend 6). {@code prod} and the explicit
 * {@code smtp} companion profile always send over SMTP. {@code dev} sends real mail only when a
 * mail password is configured ({@code MAIL_PASSWORD} in the root {@code .env} / environment, or {@code infra/secrets/spring/mail/password})
 * and otherwise logs — no credentials, no real mail (CI, a fresh clone, the live-data backend).
 * {@code test} never matches either. IntelliJ cannot evaluate these conditions and flags the
 * {@link MailSender} injection points as ambiguous — they carry an IDE-only
 * {@code @SuppressWarnings("SpringJavaInjectionPointsAutowiringInspection")}.
 */
final class MailSenderSelection {

    private static final Profiles SMTP_ALWAYS = Profiles.of("prod | smtp");
    private static final Profiles DEV = Profiles.of("dev");

    private MailSenderSelection() {
    }

    static boolean smtp(Environment env) {
        if (env.acceptsProfiles(SMTP_ALWAYS)) {
            return true;
        }
        return env.acceptsProfiles(DEV) && StringUtils.hasText(env.getProperty("spring.mail.password"));
    }

    /** {@link SmtpMailSender} is active. */
    static final class Smtp implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return smtp(context.getEnvironment());
        }
    }

    /** {@link LogMailSender} is active: {@code dev} without SMTP. */
    static final class Log implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            Environment env = context.getEnvironment();
            return env.acceptsProfiles(DEV) && !smtp(env);
        }
    }
}
