package vn.xuannhashop.presentation.api;
import java.util.Map;
import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.csrf.*;
import org.springframework.web.bind.annotation.*;
import vn.xuannhashop.business.identity.application.IdentityApplication;
import vn.xuannhashop.business.identity.application.GmailAddress;
import vn.xuannhashop.business.identity.application.HumanVerification;
import vn.xuannhashop.business.shared.DomainException;
@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthenticationManager manager;private final LoginSessions sessions;private final IdentityApplication identity;private final PasswordEncoder encoder;private final boolean googleEnabled;
    private final GmailLoginFlow gmail;
    private final HumanVerification humanVerification;
    AuthController(AuthenticationManager manager, LoginSessions sessions, IdentityApplication identity,
                   PasswordEncoder encoder, @Value("${app.google.enabled:false}") boolean googleEnabled,
                   ObjectProvider<GmailLoginFlow> gmail, HumanVerification humanVerification) {
        this.manager=manager;this.sessions=sessions;this.identity=identity;this.encoder=encoder;
        this.gmail=gmail.getIfAvailable();this.googleEnabled=googleEnabled;
        this.humanVerification=humanVerification;
        if (identity.gmailOnly() && this.gmail==null) throw new IllegalStateException("Gmail-only authentication requires Gmail OTP.");
    }
    record Login(@NotBlank @Size(max=160)String username,@NotBlank @Size(max=100)String password,String turnstileToken) {}
    record Register(@Size(max=60)String username,@Size(max=160)String email,@NotBlank @Size(min=8,max=72)String password,
                    @NotBlank @Size(max=120)String name,@NotBlank @Pattern(regexp="\\+?[0-9]{8,15}")String phone,
                    @NotBlank @Size(max=400)String address,String turnstileToken) {}
    @GetMapping("/csrf") Map<String,String> token(CsrfToken token){return Map.of("token",token.getToken(),"headerName",token.getHeaderName());}
    @GetMapping("/options") Map<String,Object> options(){return Map.of("google",googleEnabled,"gmail",gmail!=null,
        "turnstileSiteKey",humanVerification.siteKey(),"gmailOnly",identity.gmailOnly());}
    @PostMapping("/login") Object login(@RequestBody @Valid Login input,HttpServletRequest req,HttpServletResponse res){
        humanVerification.require("login",input.turnstileToken());
        String identifier=input.username();
        if (identity.gmailOnly() || (gmail!=null && identifier.contains("@"))) identifier=GmailAddress.required(identifier);
        var auth=manager.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(identifier,input.password()));
        var recognized=identity.loginIdentity(auth.getName());
        if (sessions.passwordVersion(auth)!=recognized.credentialVersion()) throw new BadCredentialsException("Thông tin xác thực đã thay đổi.");
        if (identity.gmailOnly() || "CUSTOMER".equals(recognized.account().role())) {
            if (gmail!=null) return gmail.login(recognized,identifier,req,res);
            if (recognized.gmail()!=null) throw new DomainException(503,"Xác minh Gmail chưa sẵn sàng. Vui lòng thử lại sau.");
        }
        if (gmail!=null) gmail.cancel(req);
        sessions.start(auth,req,res);return identity.me();
    }
    @PostMapping("/register") Object register(@RequestBody @Valid Register input,HttpServletRequest req,HttpServletResponse res){
        humanVerification.require("register",input.turnstileToken());
        vn.xuannhashop.business.identity.application.PasswordPolicy.validate(input.password());
        String hash=encoder.encode(input.password());
        if (gmail!=null) return gmail.registration(input.email(),new GmailLoginFlow.Contact(hash,input.name(),input.phone(),input.address()),req,res);
        return Map.of("id",identity.register(input.username(),hash,input.name(),input.phone(),input.address()));
    }
    @GetMapping("/me") Object me(){return identity.me();}
    @GetMapping("/profile") Object profile(){return identity.profile();}
    @PostMapping("/profile") void profile(@RequestBody IdentityApplication.Profile p){identity.updateProfile(p);}
}
