package vn.xuannhashop.business.identity.application;

import java.util.UUID;

public interface TrustedBrowserRepository {
    boolean add(UUID account, long version, byte[] digest, byte[] previousDigest, long seconds);

    boolean isTrusted(UUID account, long version, byte[] digest);
}
