package com.ibrhalil.forgesys.service.mail;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mail.javamail.JavaMailSender;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * K-53 / K-62 amend 6 sender selection: {@code prod} and {@code dev,smtp} → Smtp, {@code test} →
 * InMemory, {@code dev} → Log until a mail password is configured, then Smtp. No password, no real mail.
 */
class MailSenderProfileSelectionTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(JavaMailSender.class, () -> mock(JavaMailSender.class))
            .withBean(MailTemplateRenderer.class, () -> mock(MailTemplateRenderer.class))
            .withBean(MailProperties.class, () -> new MailProperties("Test <t@example.com>", "tr", null))
            .withUserConfiguration(SmtpMailSender.class, LogMailSender.class, InMemoryMailSender.class);

    @Test
    void devWithoutAMailPasswordLogs() {
        runner.withPropertyValues("spring.profiles.active=dev", "spring.mail.host=mail.example.com")
                .run(ctx -> {
                    assertThat(ctx).hasSingleBean(LogMailSender.class);
                    assertThat(ctx).doesNotHaveBean(SmtpMailSender.class);
                    assertThat(ctx).doesNotHaveBean(InMemoryMailSender.class);
                });
    }

    @Test
    void devWithABlankMailPasswordStillLogs() {
        // e.g. live-backend.sh blanks SPRING_MAIL_PASSWORD so a local password file cannot mail real users
        runner.withPropertyValues("spring.profiles.active=dev", "spring.mail.host=mail.example.com", "spring.mail.password= ")
                .run(ctx -> {
                    assertThat(ctx).hasSingleBean(LogMailSender.class);
                    assertThat(ctx).doesNotHaveBean(SmtpMailSender.class);
                });
    }

    @Test
    void devWithAMailPasswordSendsOverSmtpWithoutAnySmtpProfile() {
        runner.withPropertyValues("spring.profiles.active=dev", "spring.mail.host=mail.example.com", "spring.mail.password=secret")
                .run(ctx -> {
                    assertThat(ctx).hasSingleBean(SmtpMailSender.class);
                    assertThat(ctx).doesNotHaveBean(LogMailSender.class);
                    assertThat(ctx).doesNotHaveBean(InMemoryMailSender.class);
                });
    }

    @Test
    void devWithSmtpCompanionSendsOverSmtpEvenWithoutAPassword() {
        // E2E: Mailpit needs no login, so the explicit profile must not depend on a password
        runner.withPropertyValues("spring.profiles.active=dev,smtp", "spring.mail.host=localhost")
                .run(ctx -> {
                    assertThat(ctx).hasSingleBean(SmtpMailSender.class);
                    assertThat(ctx).doesNotHaveBean(LogMailSender.class);
                    assertThat(ctx).doesNotHaveBean(InMemoryMailSender.class);
                });
    }

    @Test
    void prodActivatesSmtpSender() {
        runner.withPropertyValues("spring.profiles.active=prod", "spring.mail.host=relay.example.com")
                .run(ctx -> {
                    assertThat(ctx).hasSingleBean(SmtpMailSender.class);
                    assertThat(ctx).doesNotHaveBean(LogMailSender.class);
                });
    }

    @Test
    void testActivatesInMemorySender() {
        runner.withPropertyValues("spring.profiles.active=test")
                .run(ctx -> {
                    assertThat(ctx).hasSingleBean(InMemoryMailSender.class);
                    assertThat(ctx).doesNotHaveBean(SmtpMailSender.class);
                    assertThat(ctx).doesNotHaveBean(LogMailSender.class);
                });
    }

    @Test
    void testNeverSendsRealMailEvenWithAPasswordSet() {
        runner.withPropertyValues("spring.profiles.active=test", "spring.mail.host=mail.example.com", "spring.mail.password=secret")
                .run(ctx -> {
                    assertThat(ctx).hasSingleBean(InMemoryMailSender.class);
                    assertThat(ctx).doesNotHaveBean(SmtpMailSender.class);
                    assertThat(ctx).doesNotHaveBean(LogMailSender.class);
                });
    }
}
