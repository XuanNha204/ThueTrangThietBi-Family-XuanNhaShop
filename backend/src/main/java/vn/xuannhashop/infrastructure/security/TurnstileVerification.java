package vn.xuannhashop.infrastructure.security;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import vn.xuannhashop.business.identity.application.HumanVerification;
import vn.xuannhashop.business.shared.DomainException;

@Component
public class TurnstileVerification implements HumanVerification {
    private static final String SITEVERIFY = "https://challenges.cloudflare.com/turnstile/v0/siteverify";
    private final RestClient client;
    private final String siteKey;
    private final String secretKey;
    private final String hostname;

    @Autowired
    public TurnstileVerification(@Value("${app.turnstile.enabled:false}") boolean enabled,
                                 @Value("${app.turnstile.site-key:}") String siteKey,
                                 @Value("${app.turnstile.secret-key:}") String secretKey,
                                 @Value("${app.turnstile.hostname:}") String hostname) {
        this(enabled, siteKey, secretKey, hostname, createClient());
    }

    TurnstileVerification(boolean enabled, String siteKey, String secretKey, String hostname, RestClient client) {
        if (enabled && (siteKey.isBlank() || secretKey.isBlank() || hostname.isBlank())) {
            throw new IllegalStateException("Turnstile requires a site key, secret key and hostname.");
        }
        this.siteKey = enabled ? siteKey : "";
        this.secretKey = secretKey;
        this.hostname = hostname;
        this.client = client;
    }

    @Override
    public String siteKey() {
        return siteKey;
    }

    @Override
    public void require(String action, String token) {
        if (siteKey.isEmpty()) return;
        if (token == null || token.isBlank() || token.length() > 2048) throw invalid();

        Verification result;
        try {
            result = client.post().uri(SITEVERIFY).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("secret", secretKey, "response", token))
                .retrieve().body(Verification.class);
        } catch (RestClientException failure) {
            throw unavailable();
        }
        if (result == null) throw unavailable();
        if (!result.success() || !hostname.equalsIgnoreCase(result.hostname()) || !action.equals(result.action())) {
            throw invalid();
        }
    }

    private static RestClient createClient() {
        var requests = new JdkClientHttpRequestFactory(
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
        requests.setReadTimeout(Duration.ofSeconds(4));
        return RestClient.builder().requestFactory(requests).build();
    }

    private static DomainException invalid() {
        return DomainException.bad("Xác minh chống bot chưa hợp lệ. Vui lòng thử lại.");
    }

    private static DomainException unavailable() {
        return new DomainException(503, "Chưa kết nối được dịch vụ xác minh. Vui lòng thử lại.");
    }

    private record Verification(boolean success, String hostname, String action) {}
}
