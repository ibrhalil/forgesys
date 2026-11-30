package com.ibrhalil.forgesys.service;

import com.ibrhalil.forgesys.common.tenant.TenantContext;
import com.ibrhalil.forgesys.entity.Company;
import com.ibrhalil.forgesys.entity.User;
import com.ibrhalil.forgesys.entity.UserAccount;
import com.ibrhalil.forgesys.entity.UserAuthToken;
import com.ibrhalil.forgesys.entity.UserAuthTokenPurpose;
import com.ibrhalil.forgesys.entity.UserProfile;
import com.ibrhalil.forgesys.exception.BusinessException;
import com.ibrhalil.forgesys.exception.ErrorCode;
import com.ibrhalil.forgesys.persistence.repository.CompanyRepository;
import com.ibrhalil.forgesys.persistence.repository.UserRepository;
import com.ibrhalil.forgesys.security.SessionRevocationService;
import com.ibrhalil.forgesys.service.mail.MailLinkBuilder;
import com.ibrhalil.forgesys.service.mail.MailMessage;
import com.ibrhalil.forgesys.service.mail.MailSender;
import com.ibrhalil.forgesys.service.mail.MailTemplate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserEmailFlowServiceTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private UserTokenService userTokenService;
    @Mock
    private MailSender mailSender;
    @Mock
    private MailLinkBuilder mailLinkBuilder;
    @Mock
    private CompanyRepository companyRepository;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private SessionRevocationService sessionRevocationService;

    private UserEmailFlowService userEmailFlowService;

    @BeforeEach
    void setUp() {
        userEmailFlowService = new UserEmailFlowService(userRepository, userTokenService, mailSender,
                mailLinkBuilder, companyRepository, passwordEncoder, sessionRevocationService);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    /* ── email verification (optional policy) ── */

    @Test
    void verifyEmail_marksUserVerified() {
        UserAuthToken token = org.mockito.Mockito.mock(UserAuthToken.class);
        User user = userFixture(UUID.randomUUID(), "user@example.com", "user");
        user.setEmailVerified(false);
        when(token.getUser()).thenReturn(user);
        when(userTokenService.consume("raw", UserAuthTokenPurpose.EMAIL_VERIFY)).thenReturn(token);
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(userRepository.save(any(User.class))).thenReturn(user);

        userEmailFlowService.verifyEmail("raw");

        assertThat(user.isEmailVerified()).isTrue();
        verify(userRepository).save(user);
    }

    @Test
    void verifyEmail_alreadyVerifiedIsNoOpSuccess() {
        UserAuthToken token = org.mockito.Mockito.mock(UserAuthToken.class);
        User user = userFixture(UUID.randomUUID(), "user@example.com", "user");
        user.setEmailVerified(true); // re-clicked link on a verified account
        when(token.getUser()).thenReturn(user);
        when(userTokenService.consume("raw", UserAuthTokenPurpose.EMAIL_VERIFY)).thenReturn(token);
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));

        userEmailFlowService.verifyEmail("raw");

        // Idempotent: no state churn, but the token is consumed either way.
        verify(userRepository, never()).save(any(User.class));
    }

    /**
     * B1 idempotency: a re-clicked link whose token is ALREADY consumed (the first
     * click did the work) succeeds silently when the user is verified — instead of
     * surfacing {@code user_token_already_used} to a benign second click.
     */
    @Test
    void verifyEmail_usedTokenOnVerifiedUserIsSilentSuccess() {
        User user = userFixture(UUID.randomUUID(), "user@example.com", "user");
        user.setEmailVerified(true);
        UserAuthToken used = org.mockito.Mockito.mock(UserAuthToken.class);
        when(used.isUsed()).thenReturn(true);
        when(used.getPurpose()).thenReturn(UserAuthTokenPurpose.EMAIL_VERIFY);
        when(used.getUser()).thenReturn(user);
        when(userTokenService.consume("raw", UserAuthTokenPurpose.EMAIL_VERIFY))
                .thenThrow(new BusinessException(ErrorCode.USER_TOKEN_ALREADY_USED));
        when(userTokenService.peek("raw")).thenReturn(Optional.of(used));
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));

        userEmailFlowService.verifyEmail("raw");

        verify(userRepository, never()).save(any(User.class));
    }

    /** The other side of B1: a used token whose user is NOT verified keeps the 400. */
    @Test
    void verifyEmail_usedTokenOnUnverifiedUserStillThrows() {
        User user = userFixture(UUID.randomUUID(), "user@example.com", "user");
        user.setEmailVerified(false);
        UserAuthToken used = org.mockito.Mockito.mock(UserAuthToken.class);
        when(used.isUsed()).thenReturn(true);
        when(used.getPurpose()).thenReturn(UserAuthTokenPurpose.EMAIL_VERIFY);
        when(used.getUser()).thenReturn(user);
        when(userTokenService.consume("raw", UserAuthTokenPurpose.EMAIL_VERIFY))
                .thenThrow(new BusinessException(ErrorCode.USER_TOKEN_ALREADY_USED));
        when(userTokenService.peek("raw")).thenReturn(Optional.of(used));
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> userEmailFlowService.verifyEmail("raw"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.USER_TOKEN_ALREADY_USED);
    }

    @Test
    void resendVerification_alreadyVerifiedThrowsConflict() {
        UUID id = UUID.randomUUID();
        User user = userFixture(id, "user@example.com", "user");
        user.setEmailVerified(true);
        when(userRepository.findById(id)).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> userEmailFlowService.resendVerification(id))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.USER_ALREADY_VERIFIED);

        verify(mailSender, never()).send(any(MailMessage.class));
    }

    @Test
    void resendVerification_issuesFreshTokenAndMailsTenantAnchoredLink() {
        TenantContext.setCurrentTenant("tenant_acme");
        UUID id = UUID.randomUUID();
        User user = userFixture(id, "user@example.com", "user");
        user.getUserProfile().setFirstName("Ali");
        user.setEmailVerified(false);
        when(userRepository.findById(id)).thenReturn(Optional.of(user));

        Company company = new Company();
        company.setSchemaName("tenant_acme");
        company.setName("Acme");
        when(companyRepository.findBySchemaName("tenant_acme")).thenReturn(Optional.of(company));
        when(userTokenService.issue(id, UserAuthTokenPurpose.EMAIL_VERIFY)).thenReturn("raw-token");
        when(userTokenService.ttl(UserAuthTokenPurpose.EMAIL_VERIFY)).thenReturn(Duration.ofHours(24));
        when(mailLinkBuilder.tenantLink("tenant_acme", "/verify-email", "raw-token"))
                .thenReturn("http://acme.localhost:3000/verify-email?token=raw-token");

        userEmailFlowService.resendVerification(id);

        ArgumentCaptor<MailMessage> captor = ArgumentCaptor.forClass(MailMessage.class);
        verify(mailSender).send(captor.capture());
        MailMessage mail = captor.getValue();
        assertThat(mail.recipient()).isEqualTo("user@example.com");
        assertThat(mail.template()).isEqualTo(MailTemplate.EMAIL_VERIFY);
        assertThat(mail.actionUrl()).isEqualTo("http://acme.localhost:3000/verify-email?token=raw-token");
        assertThat(mail.firstName()).isEqualTo("Ali");
        assertThat(mail.organizationName()).isEqualTo("Acme");
    }

    /* ── self-service password reset ── */

    @Test
    void requestPasswordReset_issuesTokenAndMailsLink() {
        TenantContext.setCurrentTenant("tenant_acme");
        UUID id = UUID.randomUUID();
        User user = userFixture(id, "user@example.com", "user");
        when(userRepository.findByEmail("user@example.com")).thenReturn(Optional.of(user));
        Company company = new Company();
        company.setSchemaName("tenant_acme");
        company.setName("Acme");
        when(companyRepository.findBySchemaName("tenant_acme")).thenReturn(Optional.of(company));
        when(userTokenService.issue(id, UserAuthTokenPurpose.PASSWORD_RESET)).thenReturn("raw-token");
        when(userTokenService.ttl(UserAuthTokenPurpose.PASSWORD_RESET)).thenReturn(Duration.ofMinutes(30));
        when(mailLinkBuilder.tenantLink("tenant_acme", "/reset-password", "raw-token"))
                .thenReturn("http://acme.localhost:3000/reset-password?token=raw-token");

        userEmailFlowService.requestPasswordReset("user@example.com");

        ArgumentCaptor<MailMessage> captor = ArgumentCaptor.forClass(MailMessage.class);
        verify(mailSender).send(captor.capture());
        assertThat(captor.getValue().template()).isEqualTo(MailTemplate.PASSWORD_RESET);
        assertThat(captor.getValue().recipient()).isEqualTo("user@example.com");
    }

    @Test
    void requestPasswordReset_unknownEmailIsSilentlyIgnored() {
        when(userRepository.findByEmail("ghost@example.com")).thenReturn(Optional.empty());

        userEmailFlowService.requestPasswordReset("ghost@example.com");

        verify(userTokenService, never()).issue(any(), any());
        verify(mailSender, never()).send(any(MailMessage.class));
    }

    @Test
    void requestPasswordReset_disabledAccountIsSilentlyIgnored() {
        UUID id = UUID.randomUUID();
        User user = userFixture(id, "user@example.com", "user");
        user.getUserAccount().setEnabled(false);
        when(userRepository.findByEmail("user@example.com")).thenReturn(Optional.of(user));

        userEmailFlowService.requestPasswordReset("user@example.com");

        verify(userTokenService, never()).issue(any(), any());
        verify(mailSender, never()).send(any(MailMessage.class));
    }

    @Test
    void resetPasswordWithToken_appliesNewPasswordAndRevokesSessions() {
        UserAuthToken token = org.mockito.Mockito.mock(UserAuthToken.class);
        UUID userId = UUID.randomUUID();
        User user = userFixture(userId, "user@example.com", "user");
        when(token.getUser()).thenReturn(user);
        when(userTokenService.consume("raw", UserAuthTokenPurpose.PASSWORD_RESET)).thenReturn(token);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(passwordEncoder.encode("new-secret")).thenReturn("$2a$12$newHash");
        when(userRepository.save(any(User.class))).thenReturn(user);

        userEmailFlowService.resetPasswordWithToken("raw", "new-secret");

        assertThat(user.getPassword()).isEqualTo("$2a$12$newHash");
        // Same revoke chain as admin reset: outstanding access tokens die via
        // tokenInvalidBefore, refresh tokens are dropped.
        verify(sessionRevocationService).revokeUser(userId);
    }

    private User userFixture(UUID id, String email, String username) {
        User user = new User();
        user.setId(id);
        user.setEmail(email);
        user.setUsername(username);
        UserAccount account = new UserAccount();
        account.setEnabled(true);
        user.setUserAccount(account);
        user.setUserProfile(new UserProfile());
        return user;
    }
}
