package vn.xuannhashop.business.identity.application;
import java.util.*;
import vn.xuannhashop.business.identity.domain.*;
public interface IdentityRepository {
    record Credentials(UserAccount account,String passwordHash,long credentialVersion) {}
    Credentials find(String username);
    Credentials findByLoginGmail(String gmail);
    boolean updatePassword(UUID account, long version, String hash);
    IdentityApplication.LoginIdentity loginIdentity(String username);
    IdentityApplication.LoginIdentity loginIdentity(UUID accountId);
    void lockGmail(String gmail);
    boolean assignGmail(UUID account, String gmail);
    UserAccount findByGoogleSubject(String subject);
    String googleSubjectOf(UUID accountId);
    void lockGoogleSubject(String subject);
    void bindGoogleSubject(String subject, UUID account);
    List<Customer> customers();
    Customer customer(UUID id);
    void addCustomer(Customer c);
    void addAccount(UserAccount a,String passwordHash);
    List<UserAccount> accounts();
    List<IdentityApplication.LoginIdentity> accountIdentities();
    void enable(UUID id,boolean enabled,boolean revokeSessions);
    void lockAccountAdministration();
    void changeRole(UUID id,String role,boolean revokeSessions);
    IdentityApplication.Profile profile(UUID customer);
    boolean updateProfile(UUID customer,IdentityApplication.Profile profile);
}
