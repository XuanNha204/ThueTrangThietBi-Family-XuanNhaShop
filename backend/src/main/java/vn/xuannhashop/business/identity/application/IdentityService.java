package vn.xuannhashop.business.identity.application;
import vn.xuannhashop.business.shared.security.ActorContext;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.xuannhashop.business.identity.domain.*;
import vn.xuannhashop.business.shared.*;
import vn.xuannhashop.business.shared.audit.ActivityService;
@Service
public class IdentityService implements IdentityApplication {
    private final IdentityRepository repository;private final ActorContext actor;private final ActivityService audit;
    private final boolean gmailOnly;
    public IdentityService(IdentityRepository r,ActorContext a,ActivityService audit,
                           @Value("${app.identity.gmail-only:false}") boolean gmailOnly){
        repository=r;actor=a;this.audit=audit;this.gmailOnly=gmailOnly;
    }
    @Override public boolean gmailOnly(){return gmailOnly;}
    public UserAccount me(){var a=actor.current();return new UserAccount(a.id(),a.username(),a.displayName(),a.role(),a.customerId(),a.enabled());}
    public List<Customer> customers(){actor.require("OWNER","MANAGER","ACCOUNTANT","INVENTORY","DELIVERY");return repository.customers();}
    public Customer customer(UUID id){var c=repository.customer(id);if(c==null)throw DomainException.missing();return c;}
    @Transactional public UUID createCustomer(String name,String phone,String address){actor.require("OWNER","MANAGER","INVENTORY");var c=validated(name,phone,address);repository.addCustomer(c);audit.record("CUSTOMER_CREATED",c.id(),"Tạo hồ sơ khách hàng");return c.id();}
    @Transactional public UUID register(String username,String passwordHash,String name,String phone,String address){
        if(username==null||!username.matches("[a-z0-9_.-]{4,60}"))throw DomainException.bad("Tên đăng nhập gồm 4–60 ký tự thường, số, dấu chấm, gạch dưới hoặc gạch ngang.");
        if(repository.find(username)!=null)throw DomainException.conflict("Tên đăng nhập đã tồn tại.");
        var c=validated(name,phone,address);repository.addCustomer(c);var id=UUID.randomUUID();
        repository.addAccount(new UserAccount(id,username,c.name(),"CUSTOMER",c.id(),true),passwordHash);return id;
    }
    @Override
    public LoginIdentity loginIdentity(String username) {
        var result = repository.loginIdentity(username);
        if (result == null || !result.account().enabled() || (gmailOnly && result.gmail() == null)) throw new DomainException(401, "Tài khoản không thể đăng nhập.");
        return result;
    }

    @Override
    public void ensureGmailAvailable(String gmail) {
        if (repository.findByLoginGmail(GmailAddress.required(gmail)) != null) {
            throw DomainException.conflict("Gmail này đã được đăng ký. Hãy chuyển sang đăng nhập.");
        }
    }

    @Override
    @Transactional
    public UserAccount registerGmail(String input, String passwordHash, String name, String phone, String address) {
        String gmail = GmailAddress.required(input);
        var contact = validated(name, phone, address);
        repository.lockGmail(gmail);
        ensureGmailAvailable(gmail);
        var account = createGmailAccount(gmail, passwordHash, contact);
        audit.system("GMAIL_CUSTOMER_REGISTERED", account.id(), "Tạo khách thuê sau khi xác minh Gmail.");
        return account;
    }

    private UserAccount createGmailAccount(String gmail, String passwordHash, Customer contact) {
        repository.addCustomer(new Customer(contact.id(), contact.name(), contact.phone(), gmail, contact.address()));
        UUID accountId = UUID.randomUUID();
        var account = new UserAccount(accountId, "gmail-" + accountId, contact.name(), "CUSTOMER", contact.id(), true);
        repository.addAccount(account, passwordHash);
        if (!repository.assignGmail(account.id(), gmail)) throw DomainException.conflict("Không thể tạo tài khoản Gmail.");
        return account;
    }

    @Override
    @Transactional
    public UserAccount enrollGmail(UUID accountId, String input) {
        if (gmailOnly) throw DomainException.bad("Đăng nhập bằng tài khoản cũ đã ngừng hỗ trợ.");
        String gmail = GmailAddress.required(input);
        repository.lockGmail(gmail);
        var current = activeCustomer(accountId);
        if (gmail.equals(current.gmail())) return current.account();
        ensureGmailAvailable(gmail);
        if (!repository.assignGmail(accountId, gmail)) {
            throw DomainException.conflict("Tài khoản đã được gắn Gmail. Hãy đăng nhập lại.");
        }
        audit.system("GMAIL_CUSTOMER_ENROLLED", accountId, "Xác minh Gmail cho tài khoản khách hiện có.");
        return current.account();
    }

    @Override
    public UserAccount gmailLogin(UUID accountId, String gmail) {
        var current = otpIdentity(accountId);
        if (!gmail.equals(current.gmail())) throw new DomainException(401, "Tài khoản đã thay đổi. Hãy đăng nhập lại.");
        return current.account();
    }

    @Override
    public long loginCredentialVersion(UUID accountId) {
        return otpIdentity(accountId).credentialVersion();
    }

    private LoginIdentity otpIdentity(UUID accountId) {
        if (!gmailOnly) return activeCustomer(accountId);
        var current = repository.loginIdentity(accountId);
        if (current == null || !current.account().enabled() || current.gmail() == null) {
            throw new DomainException(401, "Tài khoản không thể đăng nhập.");
        }
        return current;
    }

    private LoginIdentity activeCustomer(UUID accountId) {
        var current = repository.loginIdentity(accountId);
        if (current == null || !current.account().enabled() || !"CUSTOMER".equals(current.account().role())
                || current.account().customerId() == null) {
            throw new DomainException(401, "Tài khoản khách thuê không thể đăng nhập.");
        }
        return current;
    }

    @Override
    public UserAccount googleAccount(String subject) {
        UserAccount account = repository.findByGoogleSubject(Checks.text(subject, 255, "Danh tính Google"));
        if (gmailOnly) {
            if (account != null) otpIdentity(account.id());
        } else requireGoogleCustomer(account);
        return account;
    }

    private void requireGoogleCustomer(UserAccount account) {
        if (account != null && (!account.enabled() || !"CUSTOMER".equals(account.role()) || account.customerId() == null)) {
            throw new DomainException(403, "Tài khoản khách thuê không thể đăng nhập.");
        }
    }

    @Override
    public UserAccount googleGmailAccount(GoogleProfile profile) {
        String gmail = GmailAddress.required(profile.email());
        UserAccount linked = googleAccount(profile.subject());
        var credentials = repository.findByLoginGmail(gmail);
        UserAccount gmailOwner = credentials == null ? null : credentials.account();
        if (gmailOnly && gmailOwner != null && !"CUSTOMER".equals(gmailOwner.role())) {
            if (linked == null || !linked.id().equals(gmailOwner.id())) {
                throw new DomainException(403, "Tài khoản nhân sự cần dùng phương thức đăng nhập đã thiết lập.");
            }
        } else requireGoogleCustomer(gmailOwner);
        if (linked != null) {
            var identity = otpIdentity(linked.id());
            if ((identity.gmail() != null && !gmail.equals(identity.gmail()))
                    || (gmailOwner != null && !linked.id().equals(gmailOwner.id()))) {
                throw DomainException.conflict("Gmail này không khớp với tài khoản Google đã liên kết.");
            }
            return linked;
        }
        if (gmailOwner != null && repository.googleSubjectOf(gmailOwner.id()) != null) {
            throw DomainException.conflict("Gmail này đã được liên kết với tài khoản Google khác.");
        }
        return gmailOwner;
    }

    @Override
    @Transactional
    public UserAccount verifyGoogleGmail(GoogleProfile profile, UUID expected, GoogleContact contact) {
        String subject = Checks.text(profile.subject(), 255, "Danh tính Google");
        String gmail = GmailAddress.required(profile.email());
        repository.lockGoogleSubject(subject);
        repository.lockGmail(gmail);
        UserAccount account = googleGmailAccount(profile);
        if (expected != null && (account == null || !expected.equals(account.id()))) {
            throw DomainException.conflict("Tài khoản đã thay đổi. Hãy đăng nhập bằng Google lại.");
        }
        if (account == null) {
            if (contact == null) throw DomainException.conflict("Hãy bổ sung hồ sơ để đăng ký bằng Google.");
            account = createGmailAccount(gmail, null, validated(contact.name(), contact.phone(), contact.address()));
            audit.system("GOOGLE_CUSTOMER_REGISTERED", account.id(), "Tạo tài khoản sau xác thực Google và mã Gmail.");
        } else if (otpIdentity(account.id()).gmail() == null && !repository.assignGmail(account.id(), gmail)) {
            throw DomainException.conflict("Không thể liên kết Gmail. Hãy đăng nhập bằng Google lại.");
        }
        if (repository.googleSubjectOf(account.id()) == null) {
            repository.bindGoogleSubject(subject, account.id());
            audit.system("GOOGLE_CUSTOMER_LINKED", account.id(), "Liên kết Google sau khi xác minh mã Gmail.");
        }
        return otpIdentity(account.id()).account();
    }

    @Override
    @Transactional
    public UserAccount registerGoogle(GoogleProfile profile, String name, String phone, String address) {
        String subject = Checks.text(profile.subject(), 255, "Danh tính Google");
        String email = validatedEmail(Checks.text(profile.email(), 160, "Email Google"));
        Customer details = validated(name, phone, address);
        repository.lockGoogleSubject(subject);
        UserAccount existing = googleAccount(subject);
        if (existing != null) return existing;

        Customer customer = new Customer(details.id(), details.name(), details.phone(), email, details.address());
        UUID accountId = UUID.randomUUID();
        String username = "google-" + accountId;
        var account = new UserAccount(accountId, username, customer.name(), "CUSTOMER", customer.id(), true);
        repository.addCustomer(customer);
        repository.addAccount(account, null);
        repository.bindGoogleSubject(subject, accountId);
        audit.system("GOOGLE_CUSTOMER_REGISTERED", accountId, "Tạo tài khoản khách từ đăng nhập Google.");
        return account;
    }
    private Customer validated(String name,String phone,String address){
        Checks.text(phone,20,"Điện thoại");if(!phone.matches("\\+?[0-9]{8,15}"))throw DomainException.bad("Số điện thoại gồm 8–15 chữ số.");
        return new Customer(UUID.randomUUID(),Checks.text(name,120,"Họ tên"),phone,null,Checks.text(address,400,"Địa chỉ"));
    }
    public List<ManagedAccount> accounts(){
        actor.require("OWNER");
        return repository.accountIdentities().stream().filter(i -> !gmailOnly || i.gmail()!=null).map(i -> {
            var a=i.account();
            return new ManagedAccount(a.id(),a.username(),a.displayName(),a.role(),a.customerId(),a.enabled(),i.gmail());
        }).toList();
    }
    @Transactional public void enable(UUID id, boolean enabled) {
        actor.require("OWNER");
        if (actor.current().id().equals(id)) throw DomainException.bad("Không đổi trạng thái tài khoản đang sử dụng.");
        repository.lockAccountAdministration();
        var identity = repository.loginIdentity(id);
        if (identity == null) throw DomainException.missing();
        var target = identity.account();
        if (gmailOnly && (identity.gmail() == null || "OWNER".equals(target.role()))) {
            throw DomainException.bad("Không thể đổi trạng thái tài khoản này.");
        }
        if (!enabled && target.role().equals("OWNER") && target.enabled() && repository.accounts().stream()
                .filter(a -> a.enabled() && a.role().equals("OWNER")).count() <= 1) {
            throw DomainException.conflict("Phải giữ ít nhất một chủ cửa hàng hoạt động.");
        }
        if (target.enabled() == enabled) return;
        repository.enable(id, enabled, gmailOnly);
        audit.record("ACCOUNT_STATUS", id, "enabled="+enabled);
    }
    public Profile profile(){actor.require("CUSTOMER");var p=repository.profile(actor.current().customerId());if(p==null)throw DomainException.missing();return p;}
    @Transactional public void updateProfile(Profile input){
        actor.require("CUSTOMER");if(input==null)throw DomainException.bad("Thông tin liên hệ không hợp lệ.");
        var c=validated(input.name(),input.phone(),input.address());String email=validatedEmail(input.email());
        UUID id=actor.current().customerId();
        if(!repository.updateProfile(id,new Profile(c.name(),c.phone(),email,c.address(),input.version())))throw DomainException.conflict("Thông tin đã được cập nhật ở phiên khác. Hãy tải lại trước khi lưu.");
        audit.record("CUSTOMER_CONTACT_UPDATED",id,"Cập nhật liên hệ của chính mình; giữ nguyên địa chỉ trong các đơn đã lập.");
    }

    private String validatedEmail(String value) {
        String email = value == null ? null : value.strip();
        if (email == null || email.isEmpty()) return null;
        if (email.length() > 160 || !email.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) {
            throw DomainException.bad("Email không hợp lệ.");
        }
        return email;
    }
}
