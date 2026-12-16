import { useEffect, useState } from "react";
import { api, ApiError, setToken, type User } from "../lib/api";
import { useT } from "../lib/i18n";

type Done = (u: User) => void;

export function Setup({ onDone }: { onDone: Done }) {
  const { s, lang, setLang } = useT();
  const [f, setF] = useState({ farm_name: "", display_name: "", username: "", password: "" });
  const [err, setErr] = useState<string>();
  return (
    <div className="auth">
      <h1>{s.setupTitle}</h1>
      <p>{s.setupIntro}</p>
      <LangSwitch lang={lang} setLang={setLang} />
      <form
        onSubmit={async (e) => {
          e.preventDefault();
          try {
            const r = await api<{ token: string; user: User }>("/api/setup", { body: { ...f, lang } });
            setToken(r.token);
            onDone(r.user);
          } catch (x) {
            setErr((x as Error).message);
          }
        }}
      >
        <label>
          {s.farmName}
          <input required value={f.farm_name} onChange={(e) => setF({ ...f, farm_name: e.target.value })} />
        </label>
        <label>
          {s.displayName}
          <input required value={f.display_name} onChange={(e) => setF({ ...f, display_name: e.target.value })} />
        </label>
        <label>
          {s.username}
          <input
            required
            autoCapitalize="none"
            pattern="[a-zA-Z0-9_.\-]+"
            value={f.username}
            onChange={(e) => setF({ ...f, username: e.target.value })}
          />
        </label>
        <label>
          {s.password}
          <input required type="password" minLength={8} value={f.password} onChange={(e) => setF({ ...f, password: e.target.value })} />
        </label>
        {err && <p className="error">{err}</p>}
        <button className="btn">{s.create}</button>
      </form>
    </div>
  );
}

export function Login({ onDone }: { onDone: Done }) {
  const { s, lang, setLang } = useT();
  const [people, setPeople] = useState<{ username: string; display_name: string; uses_pin: boolean }[]>([]);
  const [chosen, setChosen] = useState<string | null>(null);
  const [pin, setPin] = useState("");
  const [pw, setPw] = useState({ username: "", password: "" });
  const [usePassword, setUsePassword] = useState(false);
  const [err, setErr] = useState<string>();

  useEffect(() => {
    api<typeof people>("/api/auth/users").then(setPeople).catch(() => setUsePassword(true));
  }, []);

  const login = async (body: object) => {
    try {
      const r = await api<{ token: string; user: User }>("/api/auth/login", { body });
      setToken(r.token);
      onDone(r.user);
    } catch (x) {
      setErr(x instanceof ApiError && x.status === 429 ? s.tooManyTries : (x as Error).message);
      setPin("");
    }
  };

  const pinUsers = people.filter((p) => p.uses_pin);

  return (
    <div className="auth">
      <h1>{s.appName}</h1>
      <LangSwitch lang={lang} setLang={setLang} />
      {!usePassword && !chosen && (
        <>
          <h2>{s.whoAreYou}</h2>
          <div className="people">
            {pinUsers.map((p) => (
              <button key={p.username} className="person" onClick={() => setChosen(p.username)}>
                <span className="avatar">{p.display_name.slice(0, 1)}</span>
                {p.display_name}
              </button>
            ))}
          </div>
          <button className="link" onClick={() => setUsePassword(true)}>
            {s.ownerLogin}
          </button>
        </>
      )}
      {!usePassword && chosen && (
        <form
          onSubmit={(e) => {
            e.preventDefault();
            login({ username: chosen, pin });
          }}
        >
          <h2>{people.find((p) => p.username === chosen)?.display_name}</h2>
          <label>
            {s.enterPin}
            <input
              className="pin"
              autoFocus
              inputMode="numeric"
              type="password"
              pattern="\d{6}"
              maxLength={6}
              value={pin}
              onChange={(e) => setPin(e.target.value.replace(/\D/g, ""))}
            />
          </label>
          {err && <p className="error">{err}</p>}
          <button className="btn">{s.signIn}</button>
          <button type="button" className="link" onClick={() => (setChosen(null), setErr(undefined))}>
            {s.back}
          </button>
        </form>
      )}
      {usePassword && (
        <form
          onSubmit={(e) => {
            e.preventDefault();
            login(pw);
          }}
        >
          <label>
            {s.username}
            <input autoCapitalize="none" value={pw.username} onChange={(e) => setPw({ ...pw, username: e.target.value })} />
          </label>
          <label>
            {s.password}
            <input type="password" value={pw.password} onChange={(e) => setPw({ ...pw, password: e.target.value })} />
          </label>
          {err && <p className="error">{err}</p>}
          <button className="btn">{s.signIn}</button>
          {pinUsers.length > 0 && (
            <button type="button" className="link" onClick={() => setUsePassword(false)}>
              {s.back}
            </button>
          )}
        </form>
      )}
    </div>
  );
}

export function LangSwitch({ lang, setLang }: { lang: string; setLang: (l: "en" | "th") => void }) {
  return (
    <div className="segmented">
      <button className={lang === "th" ? "on" : ""} onClick={() => setLang("th")} type="button">
        ไทย
      </button>
      <button className={lang === "en" ? "on" : ""} onClick={() => setLang("en")} type="button">
        English
      </button>
    </div>
  );
}
