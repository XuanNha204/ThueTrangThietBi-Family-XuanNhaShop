package vn.xuannhashop.business.identity.application;

public interface HumanVerification {
    String siteKey();

    void require(String action, String token);
}
