import { useEffect, useRef, useState } from 'react';

type TurnstileApi = {
  render: (
    element: HTMLElement,
    options: {
      sitekey: string;
      action: string;
      size: 'compact' | 'flexible';
      language: 'vi';
      'response-field': false;
      callback: (token: string) => void;
      'expired-callback': () => void;
      'error-callback': () => void;
    },
  ) => string;
  remove: (id: string) => void;
};

type TurnstileWindow = Window & { turnstile?: TurnstileApi };
let loadingScript: Promise<TurnstileApi> | undefined;

function loadTurnstile() {
  const browser = window as TurnstileWindow;
  if (browser.turnstile) return Promise.resolve(browser.turnstile);
  loadingScript ??= new Promise<TurnstileApi>((resolve, reject) => {
    const script = document.createElement('script');
    script.src = 'https://challenges.cloudflare.com/turnstile/v0/api.js?render=explicit';
    script.async = true;
    script.onload = () => {
      if (browser.turnstile) resolve(browser.turnstile);
      else {
        script.remove();
        reject(new Error('Turnstile unavailable'));
      }
    };
    script.onerror = () => {
      script.remove();
      reject(new Error('Turnstile unavailable'));
    };
    document.head.append(script);
  }).catch((error: unknown) => {
    loadingScript = undefined;
    throw error;
  });
  return loadingScript;
}

export function useTurnstile(siteKey?: string) {
  const [token, setToken] = useState('');
  const [revision, setRevision] = useState(0);
  return {
    token,
    setToken,
    revision,
    needsToken: Boolean(siteKey && !token),
    reset() {
      if (!siteKey) return;
      setToken('');
      setRevision((revision) => revision + 1);
    },
  };
}

export function Turnstile({
  siteKey,
  action,
  onToken,
}: {
  siteKey: string;
  action: string;
  onToken: (token: string) => void;
}) {
  const container = useRef<HTMLDivElement>(null);
  const [failed, setFailed] = useState(false);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    const element = container.current;
    if (!element) return;
    let active = true;
    let api: TurnstileApi | undefined;
    let widget: string | undefined;

    function fail() {
      if (!active) return;
      onToken('');
      setFailed(true);
    }

    void loadTurnstile()
      .then((loaded) => {
        if (!active) return;
        api = loaded;
        widget = loaded.render(element, {
          sitekey: siteKey,
          action,
          size: element.clientWidth < 300 ? 'compact' : 'flexible',
          language: 'vi',
          'response-field': false,
          callback(token) {
            if (!active) return;
            onToken(token);
            setFailed(false);
          },
          'expired-callback'() {
            if (active) onToken('');
          },
          'error-callback': fail,
        });
      })
      .catch(fail);

    return () => {
      active = false;
      if (widget !== undefined) api?.remove(widget);
      onToken('');
    };
  }, [siteKey, action, onToken, attempt]);

  return (
    <div className="form-stack">
      <div ref={container} />
      {failed && (
        <div role="status" className="inline-error">
          Chưa tải được xác minh chống bot.{' '}
          <button
            type="button"
            className="text-link"
            onClick={() => {
              setFailed(false);
              setAttempt((attempt) => attempt + 1);
            }}
          >
            Thử lại
          </button>
        </div>
      )}
    </div>
  );
}
