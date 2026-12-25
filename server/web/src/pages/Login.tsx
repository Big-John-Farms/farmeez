import { useState, type FormEvent } from "react";
import { api, ApiError, setToken, type User } from "../lib/api";
import { useT } from "../lib/i18n";
import { LangSwitch } from "../ui/LangSwitch";

type Done = (u: User) => void;

function Wordmark() {
  return <img className="wordmark" src="/brand/farmeez-wordmark.png" alt="Farmeez" />;
}

export function Login({ onDone }: { onDone: Done }) {
  const { s } = useT();
  // Names are never listed before sign-in. The person types their username
  // and one secret: the server checks it as the password or as the helper PIN.
  const [form, setForm] = useState({ username: "", secret: "" });
  const [err, setErr] = useState<string>();
  const [busy, setBusy] = useState(false);

  const login = async (e: FormEvent) => {
    e.preventDefault();
    setBusy(true);
    setErr(undefined);
    try {
      const r = await api<{ token: string; user: User }>("/api/auth/login", {
        body: { username: form.username.trim(), password: form.secret, pin: form.secret },
      });
      setToken(r.token);
      onDone(r.user);
    } catch (x) {
      setErr(x instanceof ApiError && x.status === 429 ? s.tooManyTries : (x as Error).message);
    }
    setBusy(false);
  };

  return (
    <div className="auth">
      <Wordmark />
      <h1>{s.appName}</h1>
      <LangSwitch className="auth-lang" />
      <form onSubmit={login}>
        <label>
          {s.username}
          <input
            autoCapitalize="none"
            autoComplete="username"
            value={form.username}
            onChange={(e) => setForm({ ...form, username: e.target.value })}
          />
        </label>
        <label>
          {s.pinOrPassword}
          <input
            type="password"
            autoComplete="current-password"
            value={form.secret}
            onChange={(e) => setForm({ ...form, secret: e.target.value })}
          />
        </label>
        {err && <p className="error">{err}</p>}
        <button className="btn" disabled={busy}>{s.signIn}</button>
      </form>
    </div>
  );
}
