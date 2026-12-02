package vn.xuannhashop.presentation.api;

import java.time.Instant;
import java.util.UUID;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import vn.xuannhashop.business.identity.application.GmailChallengeService;
import vn.xuannhashop.business.identity.application.IdentityApplication;
import vn.xuannhashop.business.shared.DomainException;

@RestController
@RequestMapping("/api/auth/step-up")
@ConditionalOnProperty(name = "app.gmail.enabled", havingValue = "true")
class OwnerOtpController {
    private static final String PENDING = OwnerOtpController.class.getName() + ".pending";
    private final IdentityApplication identity;
    private final GmailChallengeService codes;
    private final LoginSessions sessions;

    OwnerOtpController(IdentityApplication identity, GmailChallengeService codes, LoginSessions sessions) {
        this.identity = identity;
        this.codes = codes;
        this.sessions = sessions;
    }

    record Status(String emailHint, long expiresIn, long resendAfter) {}
    record Verification(@NotBlank @Pattern(regexp = "[0-9]{6}") String code) {}

    private record Pending(UUID challenge, UUID account, long version, Instant sentAt) {
        boolean belongsTo(IdentityApplication.LoginIdentity identity) {
            return account.equals(identity.account().id()) && version == identity.credentialVersion();
        }
    }

    @PostMapping("/start")
    ResponseEntity<Status> start(HttpServletRequest request) {
        var owner = currentOwner(request);
        var session = request.getSession(false);
        var now = Instant.now();
        var pending = session.getAttribute(PENDING) instanceof Pending existing && existing.belongsTo(owner)
            ? existing : null;
        if (pending == null || !now.isBefore(pending.sentAt().plusSeconds(GmailChallengeService.RESEND_SECONDS))) {
            UUID challenge = UUID.randomUUID();
            codes.sendOwnerApproval(challenge, owner.gmail());
            pending = new Pending(challenge, owner.account().id(), owner.credentialVersion(), Instant.now());
            session.setAttribute(PENDING, pending);
        }
        long elapsed = Instant.now().getEpochSecond() - pending.sentAt().getEpochSecond();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(
            new Status(owner.gmail().charAt(0) + "•••@gmail.com",
                Math.max(0, GmailChallengeService.CODE_TTL_SECONDS - elapsed),
                Math.max(0, GmailChallengeService.RESEND_SECONDS - elapsed)));
    }

    @PostMapping("/verify")
    ResponseEntity<Void> verify(@RequestBody @Valid Verification input,
                                HttpServletRequest request, HttpServletResponse response) {
        var owner = currentOwner(request);
        var session = request.getSession(false);
        if (!(session.getAttribute(PENDING) instanceof Pending pending) || !pending.belongsTo(owner)) {
            throw DomainException.bad("Hãy yêu cầu gửi mã xác minh quản trị trước.");
        }
        codes.verifyOwnerApproval(pending.challenge(), input.code());
        session.removeAttribute(PENDING);
        sessions.refreshOtp(request, response);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private IdentityApplication.LoginIdentity currentOwner(HttpServletRequest request) {
        var account = identity.me();
        if (!identity.gmailOnly() || !"OWNER".equals(account.role())) throw DomainException.forbidden();
        var owner = identity.loginIdentity(account.username());
        if (request.getSession(false) == null || owner.credentialVersion() != sessions.version(request)
                || !"OWNER".equals(owner.account().role()) || owner.gmail() == null) {
            throw new DomainException(401, "Phiên đăng nhập đã hết hạn. Hãy đăng nhập lại.");
        }
        return owner;
    }
}
