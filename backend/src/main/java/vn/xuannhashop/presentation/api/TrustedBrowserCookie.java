package vn.xuannhashop.presentation.api;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import org.springframework.web.util.WebUtils;
import vn.xuannhashop.business.identity.application.TrustedBrowserService;
import vn.xuannhashop.business.identity.domain.UserAccount;

@Component
class TrustedBrowserCookie {
    private static final String NAME = "__Host-XUANNHA_TRUST";
    private final TrustedBrowserService trustedBrowsers;

    TrustedBrowserCookie(TrustedBrowserService trustedBrowsers) {
        this.trustedBrowsers = trustedBrowsers;
    }

    boolean accepts(UserAccount account, long version, HttpServletRequest request) {
        return "CUSTOMER".equals(account.role()) && trustedBrowsers.isTrusted(account.id(), version, read(request));
    }

    void remember(UserAccount account, long version, HttpServletRequest request, HttpServletResponse response) {
        if (!"CUSTOMER".equals(account.role())) return;
        String token = trustedBrowsers.remember(account.id(), version, read(request));
        if (token == null) return;
        var cookie = ResponseCookie.from(NAME, token).httpOnly(true).secure(true).sameSite("Lax")
            .path("/").maxAge(TrustedBrowserService.LIFETIME).build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private String read(HttpServletRequest request) {
        var cookie = WebUtils.getCookie(request, NAME);
        return cookie == null ? null : cookie.getValue();
    }
}
