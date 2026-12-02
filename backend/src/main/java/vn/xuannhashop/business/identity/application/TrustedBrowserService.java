package vn.xuannhashop.business.identity.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

@Service
public class TrustedBrowserService {
    public static final Duration LIFETIME = Duration.ofDays(14);
    private static final Pattern TOKEN_FORMAT = Pattern.compile("[A-Za-z0-9_-]{43}");

    private final TrustedBrowserRepository repository;
    private final SecureRandom random = new SecureRandom();

    public TrustedBrowserService(TrustedBrowserRepository repository) {
        this.repository = repository;
    }

    public String remember(UUID account, long version, String previous) {
        byte[] secret = new byte[32];
        random.nextBytes(secret);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
        return repository.add(account, version, digest(token), readDigest(previous), LIFETIME.toSeconds()) ? token : null;
    }

    public boolean isTrusted(UUID account, long version, String token) {
        byte[] value = readDigest(token);
        return value != null && repository.isTrusted(account, version, value);
    }

    private byte[] readDigest(String token) {
        return token != null && TOKEN_FORMAT.matcher(token).matches() ? digest(token) : null;
    }

    private byte[] digest(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }
}
