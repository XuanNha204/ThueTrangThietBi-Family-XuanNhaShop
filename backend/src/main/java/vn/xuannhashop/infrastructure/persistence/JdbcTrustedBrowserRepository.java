package vn.xuannhashop.infrastructure.persistence;

import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import vn.xuannhashop.business.identity.application.TrustedBrowserRepository;
import static vn.xuannhashop.infrastructure.persistence.Sql.p;

@Repository
public class JdbcTrustedBrowserRepository implements TrustedBrowserRepository {
    private final Sql sql;

    public JdbcTrustedBrowserRepository(Sql sql) {
        this.sql = sql;
    }

    @Override
    @Transactional
    public boolean add(UUID account, long version, byte[] digest, byte[] previousDigest, long seconds) {
        sql.update("delete from trusted_customer_browser where expires_at <= now()", Map.of());
        sql.update("delete from trusted_customer_browser where account_id=:account and credential_version<:version",
            p("account", account, "version", version));
        if (previousDigest != null) {
            sql.update("delete from trusted_customer_browser where token_digest=:digest and account_id=:account and credential_version=:version",
                p("digest", previousDigest, "account", account, "version", version));
        }
        return sql.update("""
            insert into trusted_customer_browser(token_digest,account_id,credential_version,expires_at)
            select :digest,u.id,u.credential_version,now() + (:seconds * interval '1 second')
            from user_account u where u.id=:account and u.enabled and u.role='CUSTOMER'
                and u.login_gmail is not null and u.credential_version=:version
            """, p("digest", digest, "seconds", seconds, "account", account, "version", version)) == 1;
    }

    @Override
    public boolean isTrusted(UUID account, long version, byte[] digest) {
        return sql.one("""
            select 1 from trusted_customer_browser t
            join user_account u on u.id=t.account_id and u.credential_version=t.credential_version
            where t.token_digest=:digest and t.account_id=:account and t.credential_version=:version
                and t.expires_at>now() and u.enabled and u.role='CUSTOMER' and u.login_gmail is not null
            """, p("digest", digest, "account", account, "version", version)) != null;
    }
}
