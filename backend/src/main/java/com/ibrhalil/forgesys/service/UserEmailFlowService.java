package com.ibrhalil.forgesys.service;

import com.ibrhalil.forgesys.audit.AuditLog;
import com.ibrhalil.forgesys.common.tenant.TenantContext;
import com.ibrhalil.forgesys.entity.Company;
import com.ibrhalil.forgesys.entity.User;
import com.ibrhalil.forgesys.entity.UserAuthToken;
import com.ibrhalil.forgesys.entity.UserAuthTokenPurpose;
import com.ibrhalil.forgesys.entity.UserProfile;
import com.ibrhalil.forgesys.exception.BusinessException;
import com.ibrhalil.forgesys.exception.ErrorCode;
import com.ibrhalil.forgesys.exception.ResourceNotFoundException;
import com.ibrhalil.forgesys.persistence.repository.CompanyRepository;
import com.ibrhalil.forgesys.persistence.repository.UserRepository;
import com.ibrhalil.forgesys.security.SessionRevocationService;
import com.ibrhalil.forgesys.service.mail.MailLinkBuilder;
import com.ibrhalil.forgesys.service.mail.MailMessage;
import com.ibrhalil.forgesys.service.mail.MailSender;
import com.ibrhalil.forgesys.service.mail.MailTemplate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.UUID;

/**
 * Tenant-user flows driven by a mailed one-time token ({@link UserTokenService}): email
 * verification (optional policy) and self-service password reset. Links are anchored to
 * the current tenant's subdomain ({@link MailLinkBuilder}).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserEmailFlowService {

    private final UserRepository userRepository;
    private final UserTokenService userTokenService;
    @SuppressWarnings("SpringJavaInjectionPointsAutowiringInspection") // IDE only, see MailSenderSelection
    private final MailSender mailSender;
    private final MailLinkBuilder mailLinkBuilder;
    private final CompanyRepository companyRepository;
    private final PasswordEncoder passwordEncoder;
    private final SessionRevocationService sessionRevocationService;

    // ── email verification (optional policy) ──

    /**
     * Consumes an email-verification token and marks the address verified. Idempotent
     * for a re-clicked link whose user is already verified; public (unauthenticated) —
     * tenant scope comes from {@code TenantFilter} (subdomain-anchored link).
     */
    @Transactional
    public void verifyEmail(String rawToken) {
        UserAuthToken token;
        try {
            token = userTokenService.consume(rawToken, UserAuthTokenPurpose.EMAIL_VERIFY);
        } catch (BusinessException e) {
            if (e.errorCode() != ErrorCode.USER_TOKEN_ALREADY_USED
                    || !alreadyVerifiedWithoutConsuming(rawToken)) {
                throw e;
            }
            // Used token + verified user → the first click already did the work.
            return;
        }
        User user = userRepository.findById(token.getUser().getId())
                .orElseThrow(() -> new ResourceNotFoundException("User not found for verification token"));
        if (!user.isEmailVerified()) {
            user.setEmailVerified(true);
            userRepository.save(user);
            log.info("User email verified: userId={}", user.getId());
        }
    }

    /** Idempotency probe: a consumed EMAIL_VERIFY token whose user is already verified. */
    private boolean alreadyVerifiedWithoutConsuming(String rawToken) {
        return userTokenService.peek(rawToken)
                .filter(t -> t.getPurpose() == UserAuthTokenPurpose.EMAIL_VERIFY && t.isUsed())
                .map(t -> userRepository.findById(t.getUser().getId())
                        .map(User::isEmailVerified)
                        .orElse(false))
                .orElse(false);
    }

    /**
     * Admin-triggered resend; fail-loud (unlike creation's best-effort send): the caller
     * explicitly asked, so an SMTP failure rolls back the tx + fresh token.
     */
    @Transactional
    @AuditLog(action = "user_verification_resent", entityType = "User", entityId = "#id", entityName = "")
    public void resendVerification(UUID id) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + id));
        if (user.isEmailVerified()) {
            throw new BusinessException(ErrorCode.USER_ALREADY_VERIFIED,
                    "User's email is already verified: " + user.getEmail());
        }
        sendVerificationMail(user);
    }

    /**
     * Verification mail for a newly created user, sent AFTER the caller's commit and
     * best-effort: creation never rolls back on (or waits for) a mail failure.
     */
    public void scheduleVerificationMail(User user) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            sendVerificationMailSafe(user);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                sendVerificationMailSafe(user);
            }
        });
    }

    /** Best-effort wrapper: mail failures are logged, never propagated (admin can resend). */
    private void sendVerificationMailSafe(User user) {
        try {
            sendVerificationMail(user);
        } catch (Exception e) {
            log.error("Verification mail failed for user {} — user creation continues; admin can resend",
                    user.getId(), e);
        }
    }

    private void sendVerificationMail(User user) {
        String rawToken = userTokenService.issue(user.getId(), UserAuthTokenPurpose.EMAIL_VERIFY);
        Company company = currentCompany();
        String link = mailLinkBuilder.tenantLink(company.getSchemaName(), "/verify-email", rawToken);
        mailSender.send(new MailMessage(
                user.getEmail(),
                MailTemplate.EMAIL_VERIFY,
                link,
                displayName(user),
                company.getName(),
                userTokenService.ttl(UserAuthTokenPurpose.EMAIL_VERIFY)));
    }

    // ── self-service password reset (forgot-password / reset-password) ──

    /**
     * Forgot-password: ALWAYS returns normally — unknown/disabled address and mail
     * failure are indistinguishable (no account enumeration, no 500-vs-200 leak).
     */
    @Transactional
    public void requestPasswordReset(String email) {
        User user = userRepository.findByEmail(email).orElse(null);
        if (user == null || !user.getUserAccount().isEnabled()) {
            log.debug("Password reset requested for unknown/disabled address");
            return;
        }
        try {
            String rawToken = userTokenService.issue(user.getId(), UserAuthTokenPurpose.PASSWORD_RESET);
            Company company = currentCompany();
            String link = mailLinkBuilder.tenantLink(company.getSchemaName(), "/reset-password", rawToken);
            mailSender.send(new MailMessage(
                    user.getEmail(),
                    MailTemplate.PASSWORD_RESET,
                    link,
                    displayName(user),
                    company.getName(),
                    userTokenService.ttl(UserAuthTokenPurpose.PASSWORD_RESET)));
        } catch (Exception e) {
            log.error("Password reset mail failed — request returns silently", e);
        }
    }

    /**
     * Consumes a reset token, applies the new password and kills ALL of the user's
     * sessions (RISK-21/K-34 revoke chain — same as admin reset).
     */
    @Transactional
    @AuditLog(action = "user_password_reset_self", entityType = "User", entityId = "", entityName = "")
    public void resetPasswordWithToken(String rawToken, String newPassword) {
        UserAuthToken token = userTokenService.consume(rawToken, UserAuthTokenPurpose.PASSWORD_RESET);
        User user = userRepository.findById(token.getUser().getId())
                .orElseThrow(() -> new ResourceNotFoundException("User not found for reset token"));
        user.setPassword(passwordEncoder.encode(newPassword));
        sessionRevocationService.revokeUser(user.getId());
        userRepository.save(user);
        log.info("Self-service password reset completed: userId={}", user.getId());
    }

    /** First name when present; the template's greeting falls back gracefully. */
    private String displayName(User user) {
        UserProfile profile = user.getUserProfile();
        return profile == null ? null : profile.getFirstName();
    }

    private Company currentCompany() {
        String schemaName = TenantContext.getCurrentTenant().orElse(null);
        if (schemaName == null || schemaName.isBlank() || "public".equals(schemaName)) {
            throw new IllegalStateException("Verification mail requires an active tenant context");
        }
        return companyRepository.findBySchemaName(schemaName)
                .orElseThrow(() -> new IllegalStateException("No company for tenant schema " + schemaName));
    }
}
