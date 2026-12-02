package vn.xuannhashop.presentation.api;
import java.util.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
import vn.xuannhashop.business.identity.application.AccountAdministrationApplication;
@RestController
@RequestMapping("/api/accounts")
public class AccountAdministrationController {
    private final AccountAdministrationApplication accounts;
    private final LoginSessions sessions;
    public AccountAdministrationController(AccountAdministrationApplication accounts,LoginSessions sessions){
        this.accounts=accounts;this.sessions=sessions;
    }
    record RoleInput(String expectedRole,String role,String reason) {}
    @PostMapping Object create(@RequestBody AccountAdministrationApplication.CreateStaff c,@RequestHeader("Idempotency-Key")String key){return Map.of("id",accounts.createStaff(c,key));}
    @PostMapping("/{id}/role") void role(@PathVariable UUID id,@RequestBody RoleInput c,
            @RequestHeader("Idempotency-Key")String key,HttpServletRequest req){
        sessions.requireRecentOtp(req);
        accounts.changeRole(id,c.expectedRole(),c.role(),c.reason(),key);
    }
}
