import { useEffect, useState } from 'react';
import type { FormEvent } from 'react';
import { clearCsrf, request } from '../../shared/api';
import { Button, Dialog } from '../../shared/ui';

export const ownerOtpRequired = 'OWNER_OTP_REQUIRED';

type ApprovalCode = { emailHint: string; expiresIn: number; resendAfter: number };

export function OwnerOtpDialog({
  onVerified,
  onClose,
}: {
  onVerified: () => Promise<void>;
  onClose: () => void;
}) {
  const [challenge, setChallenge] = useState<ApprovalCode | null>(null);
  const [time, setTime] = useState({ expires: 0, resend: 0 });
  const [code, setCode] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => {
    if (!challenge) return;
    const start = Date.now();
    const update = () => {
      const elapsed = Math.floor((Date.now() - start) / 1000);
      setTime({
        expires: Math.max(0, challenge.expiresIn - elapsed),
        resend: Math.max(0, challenge.resendAfter - elapsed),
      });
    };
    update();
    const timer = window.setInterval(update, 1000);
    return () => window.clearInterval(timer);
  }, [challenge]);

  async function sendCode() {
    setError('');
    setBusy(true);
    try {
      const result = await request<ApprovalCode>('/auth/step-up/start', { method: 'POST' });
      setChallenge(result);
      setCode('');
    } catch (failure) {
      setError((failure as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function verify(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError('');
    setBusy(true);
    try {
      await request('/auth/step-up/verify', { method: 'POST', body: { code } });
      clearCsrf();
      await onVerified();
    } catch (failure) {
      setError((failure as Error).message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <Dialog
      title="Xác minh thao tác quản trị"
      description="Xác minh Gmail của Chủ cửa hàng để lưu thay đổi bạn vừa chọn."
      showToastError={false}
      onClose={() => {
        if (!busy) onClose();
      }}
    >
      {error && (
        <div className="inline-error" role="alert">
          {error}
        </div>
      )}
      {challenge ? (
        <form className="form-stack" onSubmit={verify}>
          <label className="field">
            <span>Mã xác minh gửi đến {challenge.emailHint}</span>
            <input
              autoFocus
              inputMode="numeric"
              autoComplete="one-time-code"
              pattern="[0-9]{6}"
              maxLength={6}
              value={code}
              onChange={(event) => setCode(event.target.value.replace(/[^0-9]/g, ''))}
              required
            />
            <small>
              {time.expires
                ? `Mã còn hiệu lực ${time.expires} giây.`
                : 'Mã đã hết hạn. Hãy gửi lại.'}
            </small>
          </label>
          <div className="dialog-actions">
            <Button
              type="button"
              className="secondary"
              disabled={busy || time.resend > 0}
              onClick={() => void sendCode()}
            >
              {time.resend ? `Gửi lại sau ${time.resend} giây` : 'Gửi lại mã'}
            </Button>
            <Button type="submit" busy={busy} disabled={time.expires === 0}>
              Xác minh và lưu
            </Button>
          </div>
        </form>
      ) : (
        <div className="dialog-actions">
          <Button type="button" className="secondary" disabled={busy} onClick={onClose}>
            Hủy
          </Button>
          <Button type="button" busy={busy} onClick={() => void sendCode()}>
            Gửi mã quản trị
          </Button>
        </div>
      )}
    </Dialog>
  );
}
