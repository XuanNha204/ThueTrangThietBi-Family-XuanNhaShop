# Ubuntu VPS deployment

Application: React/TypeScript, Spring Boot 17, PostgreSQL17. Public hostname: `mywebapp.id.vn`. Keep all `.env`, secret files, backups, data and private uploads outside Git. `Docs` is deliberately excluded at the owner's request.

## First deployment

```bash
cd /opt/xuannhashop
bash deploy/prepare.sh
# Edit deploy/.env: domain, address, owner name, bootstrap username.
# Read bootstrap password privately from deploy/secrets/bootstrap_password.
cd deploy
docker compose build
docker compose up -d
```

The default configuration owns ports80/443 and manages TLS through Caddy. For a VPS already running Nginx, use **both compose files** instead:

```bash
docker compose -f compose.yml -f compose.nginx.yml config --quiet
docker compose -f compose.yml -f compose.nginx.yml build
docker compose -f compose.yml -f compose.nginx.yml up -d
```

Configure the existing Nginx to terminate HTTPS for this hostname and proxy to `http://127.0.0.1:8088`, setting Host, X-Real-IP and X-Forwarded-Proto. Do not expose port8088 publicly. Preserve other virtual hosts. After first owner login, turn BOOTSTRAP_ENABLED=false and recreate backend. No sample data is created in prod.

## Cloudflare

Add the domain to your own Cloudflare account (Free plan is sufficient to start), preserve existing DNS records and replace the registrar nameservers with the two assigned by Cloudflare. Set A `@` to160.236.192.20, enable proxy and choose SSL/TLS **Full (strict)** with a valid origin certificate. Never use Flexible.

Bypass cache for `/api/*`, login and private pages; use managed WAF rules available on the plan. Do not challenge or cache `/api/integrations/sepay/webhook`; HMAC verification remains required. In Nginx trust CF-Connecting-IP only from the official Cloudflare CIDR list. Origin IP allowlisting/mTLS may be enabled after proxy is active and certificate renewal/other hosted domains are accounted for; do not firewall a shared VPS blindly.

Cloudflare zone activation, registrar nameservers and account settings require the owner's account access. DNS pointing directly to the VPS does not mean Cloudflare protection is enabled.

### Turnstile on authentication forms

Create a Managed widget for the public hostname. Set `TURNSTILE_SITE_KEY` in `deploy/.env`, store its secret key in `deploy/secrets/turnstile_secret` (readable by backend UID 10001 only), and append `compose.turnstile.yml` to the active `COMPOSE_FILE` list. Rebuild the backend and web images and recreate both services. Caddy already allows the Turnstile script and iframe origin.

The site key is served via `/api/auth/options`. With the overlay active, password sign-in, account registration, and password reset code requests require a valid Turnstile token for the configured hostname and form action. Test these forms with the production hostname after deployment.

### Verified Gmail and staff roles

The Gmail Compose overlay requires verified Gmail plus OTP for production sign-in, including staff and owner. Google sign-in for a privileged account requires an existing Google link and Gmail OTP. Provision the first owner operationally after the account has verified Gmail and has a usable sign-in method. Take a database backup before retiring legacy accounts. Preserve their account rows for historical references.

Staff register as customers. The owner locates their verified Gmail in account settings and assigns a staff role with a reason. Role and account status changes require owner OTP verification within the last five minutes. Changes invalidate the affected account's old sessions. The owner role is managed operationally, and Gmail-only self-service password recovery is reserved for customer accounts.


After proving Gmail OTP, customers can opt in to a trusted browser for 14 days. The host-only, secure cookie carries a random token, with its digest, expiry, account and credential version stored server-side. Logout ends the session. A returning customer must still complete password or previously linked Google sign-in. Password and role changes, and account locking or re-enabling, invalidate earlier trust. Staff and the owner still use OTP at every sign-in.

Owners can refresh OTP in the account settings dialog when a sensitive action needs recent verification. The dedicated management OTP uses the existing five-minute expiry, resend cooldown, and attempt limit. Successful verification rotates the session ID and CSRF token before the browser retries the action.


## Operations

Only web ports are public. DB and backend stay on private Docker networks. Use a dedicated SePay HMAC secret in `deploy/secrets/sepay_secret`; enable webhook only after configuring the receiving bank and verifying a real transaction. URL: `https://mywebapp.id.vn/api/integrations/sepay/webhook`.

Run `bash backup.sh` regularly, copy backups off the VPS, and periodically run `bash restore-check.sh <trusted-backup-folder>` to restore into a separate DB/volume. Backup pauses backend briefly for consistent DB/files. Timer templates are provided; daily backup is not PITR/RPO15m. Never run `down -v` on production. Keep release image tags and take a backup before migration/update.

Runtime secrets are generated on the VPS and must not be copied into Git. HTTPS cookies are Secure, sessions require login again after backend restart, PDF upload is disabled until content scanning is configured. Business rules and missing features still require shop acceptance; deployment checks alone are not full business acceptance.
