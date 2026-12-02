package vn.xuannhashop.presentation.api;

import java.time.Instant;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.stereotype.Component;
import vn.xuannhashop.business.identity.application.IdentityApplication;
import vn.xuannhashop.business.identity.domain.UserAccount;
import vn.xuannhashop.business.shared.DomainException;

@Component
class LoginSessions {
    private static final String OTP_VERIFIED_AT = LoginSessions.class.getName() + ".otpVerifiedAt";
    private final SecurityContextRepository contexts;
    private final SessionAuthenticationStrategy strategy;
    private final CsrfTokenRepository csrf;
    private final IdentityApplication identity;
    private final SessionVersion versions;

    LoginSessions(SecurityContextRepository contexts, SessionAuthenticationStrategy strategy, CsrfTokenRepository csrf,
                  IdentityApplication identity, SessionVersion versions) {
        this.contexts = contexts;
        this.strategy = strategy;
        this.csrf = csrf;
        this.identity = identity;
        this.versions = versions;
    }

    void start(Authentication authentication, HttpServletRequest request, HttpServletResponse response) {
        start(authentication, passwordVersion(authentication), request, response);
    }

    private void start(Authentication authentication, long credentialVersion, HttpServletRequest request, HttpServletResponse response) {
        strategy.onAuthentication(authentication, request, response);
        request.getSession().removeAttribute(OTP_VERIFIED_AT);
        versions.save(request, credentialVersion);
        save(authentication, request, response);
    }

    void start(UserAccount account, HttpServletRequest request, HttpServletResponse response) {
        start(account, identity.loginIdentity(account.username()).credentialVersion(), request, response);
    }

    void start(UserAccount account, long version, HttpServletRequest request, HttpServletResponse response) {
        start(localAuthentication(account), version, request, response);
    }

    long passwordVersion(Authentication authentication) {
        return versions.authenticated(authentication);
    }

    long version(HttpServletRequest request) {
        return versions.current(request);
    }

    void end(HttpServletRequest request) {
        SecurityContextHolder.clearContext();
        var session = request.getSession(false);
        if (session != null) session.invalidate();
    }

    void markOtp(HttpServletRequest request) {
        request.getSession().setAttribute(OTP_VERIFIED_AT, Instant.now());
    }

    void refreshOtp(HttpServletRequest request, HttpServletResponse response) {
        request.changeSessionId();
        csrf.saveToken(null, request, response);
        markOtp(request);
    }

    void requireRecentOtp(HttpServletRequest request) {
        if (!identity.gmailOnly()) return;
        if (!"OWNER".equals(identity.me().role())) throw DomainException.forbidden();
        var session = request.getSession(false);
        if (session == null || !(session.getAttribute(OTP_VERIFIED_AT) instanceof Instant verified)
                || !verified.isAfter(Instant.now().minusSeconds(300))) {
            throw new OwnerOtpRequired();
        }
    }

    static class OwnerOtpRequired extends RuntimeException {
        OwnerOtpRequired() {
            super("Hãy xác minh OTP trước khi thay đổi quyền hoặc trạng thái tài khoản.");
        }
    }

    void beginPending(HttpServletRequest request, HttpServletResponse response) {
        request.getSession().removeAttribute(OTP_VERIFIED_AT);
        request.changeSessionId();
        save(null, request, response);
    }

    void finishOAuthLogin(UserAccount account, HttpServletRequest request, HttpServletResponse response) {
        // The OAuth authentication filter has already rotated the session ID.
        if (account != null) versions.save(request, identity.loginIdentity(account.username()).credentialVersion());
        save(account == null ? null : localAuthentication(account), request, response);
    }

    private Authentication localAuthentication(UserAccount account) {
        var user = User.withUsername(account.username()).password("").roles(account.role()).build();
        return UsernamePasswordAuthenticationToken.authenticated(user, null, user.getAuthorities());
    }

    private void save(Authentication authentication, HttpServletRequest request, HttpServletResponse response) {
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        contexts.saveContext(context, request, response);
        csrf.saveToken(null, request, response);
    }
}
