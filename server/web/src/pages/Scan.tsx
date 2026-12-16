import QrScanner from "qr-scanner";
import { useEffect, useRef, useState } from "react";
import { useNavigate } from "react-router";
import { useT } from "../lib/i18n";

/** Accepts a label URL (https://host/i/CODE) or a bare code. */
export function codeFrom(text: string): string | null {
  const m = text.trim().match(/\/i\/([A-Za-z0-9]{4,16})\/?$/) ?? text.trim().match(/^([A-Za-z0-9]{4,16})$/);
  return m ? m[1].toUpperCase() : null;
}

export function Scan() {
  const { s } = useT();
  const video = useRef<HTMLVideoElement>(null);
  const navigate = useNavigate();
  const [err, setErr] = useState<string>();
  const [code, setCode] = useState("");

  useEffect(() => {
    if (!video.current) return;
    const scanner = new QrScanner(
      video.current,
      (result) => {
        const c = codeFrom(result.data);
        if (c) {
          scanner.stop();
          navigate(`/i/${c}`);
        }
      },
      { preferredCamera: "environment", highlightScanRegion: true, returnDetailedScanResult: true },
    );
    scanner.start().catch((e) => setErr(String(e)));
    return () => scanner.destroy();
  }, [navigate]);

  return (
    <section>
      <h1>{s.scan}</h1>
      <p className="muted">{s.scanHint}</p>
      <div className="scanner">
        <video ref={video} muted playsInline />
      </div>
      {err && <p className="error">{err}</p>}
      <form
        className="row"
        onSubmit={(e) => {
          e.preventDefault();
          const c = codeFrom(code);
          if (c) navigate(`/i/${c}`);
        }}
      >
        <input placeholder={s.enterCode} autoCapitalize="characters" value={code} onChange={(e) => setCode(e.target.value)} />
        <button className="btn">{s.open}</button>
      </form>
    </section>
  );
}
