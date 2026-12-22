// Cartoon item pictures (helper C, M1B.10): one friendly new picture per species and place,
// same style everywhere: thick soft outline, flat colors, round shapes, calm background disc.
// Usage: <ItemPicture item={asset} size={96} />. Real photo first, then species picture, then family.
import { useState, type ReactNode } from "react";
import { Photo } from "../lib/app";
import { itemName } from "../lib/app";

const O = "#3a2a1f";
const SW = 5;
const line = { stroke: O, strokeWidth: SW, strokeLinejoin: "round" as const, strokeLinecap: "round" as const };
const C = {
  cream: "#fff3d1", white: "#fffdf4", yellow: "#ffd24a", orange: "#f6a03c", red: "#ea5a45",
  pink: "#ff9db0", purple: "#9666d1", violet: "#6f4bb8", green: "#65bb5b", dgreen: "#2e7d4f",
  lgreen: "#a9db70", lime: "#c9e47c", brown: "#8b5a3c", dbrown: "#5a3826", blue: "#66c5ea",
  dblue: "#2b7fa8", gray: "#b9c2c8", dgray: "#66727a", grayblue: "#8eb0c2",
};

function Eyes({ l = 78, r = 122, y = 94, big = 1 }: { l?: number; r?: number; y?: number; big?: number }) {
  const eye = (x: number, k: string) => (
    <g key={k}>
      <ellipse cx={x} cy={y} rx={8 * big} ry={10 * big} fill="#fff" {...line} strokeWidth={3.5} />
      <circle cx={x + 1.5} cy={y + 2} r={4.8 * big} fill={O} />
      <circle cx={x + 3.2} cy={y - 1.5} r={1.7 * big} fill="#fff" />
    </g>
  );
  return <g>{eye(l, "l")}{eye(r, "r")}</g>;
}
function Smile({ x = 100, y = 122, w = 20 }: { x?: number; y?: number; w?: number }) {
  return <path d={`M${x - w / 2} ${y} Q${x} ${y + w * 0.65} ${x + w / 2} ${y}`} fill="none" {...line} strokeWidth={4} />;
}
function Leaf({ x, y, rot = 0, s = 1, fill = C.green }: { x: number; y: number; rot?: number; s?: number; fill?: string }) {
  return <path d="M0 0 C14 -18 36 -18 52 0 C36 18 14 18 0 0Z" transform={`translate(${x} ${y}) rotate(${rot}) scale(${s})`} fill={fill} {...line} strokeWidth={4} />;
}
function Ground() {
  return <ellipse cx="100" cy="170" rx="62" ry="11" fill="rgb(0 0 0 / 0.12)" />;
}
function Lotus({ x = 166, y = 160 }: { x?: number; y?: number }) {
  return (
    <g transform={`translate(${x} ${y}) scale(0.55)`}>
      <path d="M0 8 C-8 -4 -22 0 -22 8 C-22 2 -30 0 -30 0 C-30 12 -16 20 0 20 C16 20 30 12 30 0 C30 0 22 2 22 8 C22 0 8 -4 0 8Z" fill={C.pink} {...line} strokeWidth={4} />
    </g>
  );
}

// ── Animals ────────────────────────────────────────────────────────────────
function Chicken({ egg = false, plump = false }: { egg?: boolean; plump?: boolean }) {
  return (
    <>
      <Ground />
      {egg && <ellipse cx="164" cy="160" rx="15" ry="19" fill={C.cream} {...line} />}
      <path d="M88 152 C82 174 90 184 100 184 C96 174 98 162 102 154Z" fill={C.orange} {...line} />
      <path d="M116 152 C116 174 126 182 134 180 C128 170 128 160 126 152Z" fill={C.orange} {...line} />
      <ellipse cx="102" cy={plump ? 128 : 130} rx={plump ? 56 : 46} ry={plump ? 56 : 48} fill={C.cream} {...line} />
      <path d="M56 118 C30 104 26 138 48 148 C46 132 54 120 66 118Z" fill={C.cream} {...line} />
      <path d="M66 74 C58 54 76 52 78 70 C84 48 100 54 94 76 C108 62 118 76 104 88" fill={C.red} {...line} strokeWidth={4} />
      <circle cx="88" cy="98" r="36" fill={C.cream} {...line} />
      <Eyes l={76} r={102} y={94} />
      <path d="M85 108 L112 116 L88 122 Z" fill={C.orange} {...line} strokeWidth={4} />
      <path d="M98 122 C94 130 102 134 106 126" fill={C.red} {...line} strokeWidth={3.5} />
      {plump && <path d="M118 138 C142 142 148 160 134 168" fill="none" {...line} strokeWidth={4} />}
    </>
  );
}
function Duck({ muscovy = false }: { muscovy?: boolean }) {
  return (
    <>
      <Ground />
      <ellipse cx="100" cy="130" rx="54" ry="42" fill={C.white} {...line} />
      <path d="M52 126 C24 108 18 146 44 152 C42 136 50 128 62 124Z" fill={C.white} {...line} />
      <path d="M90 92 C82 66 102 64 102 88Z" fill={C.white} {...line} />
      <circle cx="92" cy="94" r="32" fill={C.white} {...line} />
      {muscovy && <path d="M66 88 C58 72 68 64 74 76 C74 60 88 58 88 74 C94 62 106 70 98 86 C88 78 76 80 66 88Z" fill={C.red} {...line} strokeWidth={4} />}
      <Eyes l={82} r={104} y={90} />
      <path d="M84 106 C68 102 62 116 80 118 C94 120 112 114 120 110 C112 104 100 106 92 108Z" fill={C.orange} {...line} strokeWidth={4} />
      <Lotus x={164} y={166} />
    </>
  );
}
function Quail() {
  return (
    <>
      <Ground />
      <ellipse cx="100" cy="130" rx="42" ry="40" fill={C.brown} {...line} />
      <ellipse cx="102" cy="140" rx="26" ry="24" fill={C.cream} {...line} strokeWidth={4} />
      <circle cx="96" cy="88" r="30" fill={C.brown} {...line} />
      <path d="M86 68 C80 48 96 48 98 64 C102 46 116 52 110 70Z" fill={C.dbrown} {...line} strokeWidth={4} />
      <Eyes l={84} r={104} y={86} />
      <path d="M92 98 L106 100 L94 108Z" fill={C.yellow} {...line} strokeWidth={3.5} />
      {[0, 1, 2].map((i) => <circle key={i} cx={128 + i * 7} cy={126 + i * 9} r="3" fill={C.cream} />)}
      <path d="M90 158 L88 174 M112 158 L114 174" stroke={C.orange} strokeWidth="6" strokeLinecap="round" />
    </>
  );
}
function Goat() {
  return (
    <>
      <Ground />
      {/* Neck and chest behind the head */}
      <path d="M62 170 C66 146 78 132 96 126 L132 152 C122 164 108 172 94 176Z" fill={C.white} {...line} />
      {/* Long horn sweeping back over the head with ridges */}
      <path d="M96 82 C84 56 58 42 38 54 C56 50 70 62 78 86Z" fill={C.gray} {...line} strokeWidth={4} />
      <path d="M68 58 L58 50 M78 66 L68 56 M86 76 L76 66" stroke={O} strokeWidth="3" strokeLinecap="round" />
      {/* Long floppy ear hanging down behind the eye */}
      <path d="M90 96 C68 98 54 116 60 138 C66 152 84 142 94 120Z" fill={C.cream} {...line} />
      {/* Side-profile head with long snout */}
      <path d="M80 88 C94 68 122 68 134 86 C142 96 150 110 160 122 C168 132 162 144 150 146 L120 150 C98 152 80 140 74 120 C70 106 72 96 80 88Z" fill={C.white} {...line} />
      {/* Small pink nose and mouth at the snout */}
      <ellipse cx="154" cy="132" rx="10" ry="8" fill={C.pink} {...line} strokeWidth={3.5} />
      <circle cx="157" cy="131" r="3" fill={O} />
      <path d="M144 143 Q153 148 159 141" fill="none" {...line} strokeWidth={3.5} />
      {/* Goat eye with a horizontal pupil */}
      <circle cx="110" cy="104" r="11" fill="#fff" {...line} strokeWidth={3.5} />
      <ellipse cx="112" cy="104" rx="6" ry="3.5" fill={O} />
      <circle cx="115" cy="102" r="1.7" fill="#fff" />
      {/* Pointed chin beard */}
      <path d="M118 150 C114 166 120 180 126 188 C132 178 136 164 132 148Z" fill={C.gray} {...line} strokeWidth={4} />
    </>
  );
}
function Cow() {
  return (
    <>
      <Ground />
      <path d="M58 78 C34 60 36 40 58 46 C62 56 68 66 78 72Z" fill={C.cream} {...line} />
      <path d="M142 78 C166 60 164 40 142 46 C138 56 132 66 122 72Z" fill={C.cream} {...line} />
      <ellipse cx="50" cy="88" rx="17" ry="10" fill={C.cream} {...line} strokeWidth={4} transform="rotate(-28 50 88)" />
      <ellipse cx="150" cy="88" rx="17" ry="10" fill={C.cream} {...line} strokeWidth={4} transform="rotate(28 150 88)" />
      <ellipse cx="100" cy="120" rx="52" ry="52" fill={C.white} {...line} />
      <path d="M56 100 C72 84 92 92 88 112 C82 126 60 124 56 100Z" fill={O} />
      <path d="M120 132 C134 116 152 124 148 142 C140 154 124 148 120 132Z" fill={O} />
      <circle cx="124" cy="88" r="12" fill={O} />
      <Eyes l={84} r={116} y={108} big={0.85} />
      <ellipse cx="100" cy="146" rx="25" ry="18" fill={C.pink} {...line} strokeWidth={4} />
      <circle cx="91" cy="145" r="4" fill={C.dbrown} /><circle cx="109" cy="145" r="4" fill={C.dbrown} />
      <Smile y={154} w={14} />
    </>
  );
}
function Buffalo() {
  return (
    <>
      <Ground />
      <path d="M48 94 C18 84 22 58 44 66 C64 72 60 88 74 92Z" fill={C.gray} {...line} />
      <path d="M152 94 C182 84 178 58 156 66 C136 72 140 88 126 92Z" fill={C.gray} {...line} />
      <ellipse cx="100" cy="118" rx="54" ry="50" fill={C.dgray} {...line} />
      <Eyes l={80} r={120} y={108} big={0.85} />
      <ellipse cx="100" cy="144" rx="34" ry="24" fill={C.gray} {...line} strokeWidth={4} />
      <circle cx="88" cy="144" r="4" fill={O} /><circle cx="112" cy="144" r="4" fill={O} />
      <Smile y={154} w={16} />
      <path d="M64 80 C52 66 62 56 72 66" fill="none" {...line} strokeWidth={4} />
    </>
  );
}
function Pig() {
  return (
    <>
      <Ground />
      <path d="M64 78 C48 52 66 42 82 66 C92 48 108 48 118 66 C134 42 152 52 136 78" fill={C.pink} {...line} />
      <ellipse cx="100" cy="118" rx="54" ry="50" fill={C.pink} {...line} />
      <Eyes l={78} r={122} y={104} big={0.85} />
      <ellipse cx="100" cy="134" rx="24" ry="18" fill="#f3a0ad" {...line} strokeWidth={4} />
      <circle cx="92" cy="134" r="4" fill={O} /><circle cx="108" cy="134" r="4" fill={O} />
      <Smile y={148} w={14} />
    </>
  );
}
function Rabbit() {
  return (
    <>
      <Ground />
      <ellipse cx="74" cy="56" rx="16" ry="42" fill={C.white} {...line} transform="rotate(-8 74 56)" />
      <ellipse cx="126" cy="56" rx="16" ry="42" fill={C.white} {...line} transform="rotate(8 126 56)" />
      <ellipse cx="74" cy="58" rx="7" ry="26" fill={C.pink} transform="rotate(-8 74 58)" />
      <ellipse cx="126" cy="58" rx="7" ry="26" fill={C.pink} transform="rotate(8 126 58)" />
      <ellipse cx="100" cy="124" rx="48" ry="44" fill={C.white} {...line} />
      <Eyes l={82} r={118} y={114} big={0.85} />
      <path d="M95 130 L105 130 L100 138Z" fill={C.pink} {...line} strokeWidth={3.5} />
      <Smile y={146} w={16} />
      <path d="M58 140 L40 144 M58 148 L42 154 M142 140 L160 144 M142 148 L158 154" {...line} strokeWidth={3.5} />
    </>
  );
}
function Fish({ cat = true }: { cat?: boolean }) {
  return (
    <>
      <ellipse cx="100" cy="162" rx="58" ry="10" fill={C.blue} opacity="0.35" />
      <path d="M54 106 C28 82 26 132 54 126Z" fill={cat ? C.dgray : C.orange} {...line} />
      <path d="M100 66 C102 40 128 42 126 72" fill={cat ? C.grayblue : C.orange} {...line} />
      <ellipse cx="102" cy="112" rx="58" ry="40" fill={cat ? C.grayblue : C.white} {...line} />
      {cat && <ellipse cx="108" cy="126" rx="38" ry="20" fill={C.cream} opacity="0.65" />}
      <Eyes l={74} r={108} y={102} big={0.8} />
      <path d="M128 116 C144 116 150 124 142 128 C134 130 126 126 122 124" fill="none" {...line} strokeWidth={4} />
      {cat ? (
        <>
          <path d="M54 120 C34 112 30 124 46 128 M58 128 C38 130 36 142 52 140 M60 114 C42 100 34 112 48 118" fill="none" {...line} strokeWidth={3.5} />
        </>
      ) : (
        <path d="M72 104 C82 94 112 96 122 110 M76 118 C88 128 112 128 124 118" fill="none" stroke={C.orange} strokeWidth="4" strokeLinecap="round" />
      )}
    </>
  );
}
function Tilapia() {
  return (
    <>
      <ellipse cx="100" cy="168" rx="60" ry="9" fill={C.blue} opacity="0.35" />
      {/* Broad fan tail */}
      <path d="M158 118 C178 104 194 108 188 122 L184 130 L188 140 C194 158 174 162 156 142Z" fill={C.dblue} {...line} strokeWidth={4} />
      <path d="M172 120 L182 116 M172 138 L183 142" stroke={C.blue} strokeWidth="3.5" strokeLinecap="round" />
      {/* Long spiny dorsal fin along the back */}
      <path d="M54 102 L62 76 L74 94 L84 70 L96 92 L106 68 L116 92 L126 74 L134 96 L142 82 L148 108 C130 94 82 94 54 102Z" fill={C.dblue} {...line} strokeWidth={4} />
      {/* Deep oval body, facing left */}
      <ellipse cx="102" cy="122" rx="66" ry="44" fill={C.blue} {...line} />
      <path d="M44 136 C72 158 134 158 160 134 C134 146 72 146 44 136Z" fill={C.cream} opacity="0.75" />
      {/* Dark vertical tilapia bars */}
      <path d="M72 88 C66 108 66 132 74 152 M98 84 C92 108 92 136 99 156 M124 88 C128 108 128 132 122 152" fill="none" stroke={C.dblue} strokeWidth="7" strokeLinecap="round" opacity="0.55" />
      {/* Pectoral fin */}
      <path d="M74 132 C90 120 106 122 112 138 C98 146 82 142 74 132Z" fill={C.orange} {...line} strokeWidth={4} />
      {/* Eye and mouth */}
      <circle cx="64" cy="110" r="12" fill="#fff" {...line} strokeWidth={3.5} />
      <circle cx="62" cy="111" r="5.5" fill={O} />
      <circle cx="64" cy="108" r="2" fill="#fff" />
      <path d="M38 128 Q52 136 66 128" fill="none" {...line} strokeWidth={4.5} />
      <path d="M42 122 Q48 118 54 122" fill="none" {...line} strokeWidth={3.5} />
    </>
  );
}
function Frog() {
  return (
    <>
      <Ground />
      <ellipse cx="100" cy="140" rx="52" ry="34" fill={C.green} {...line} />
      <circle cx="74" cy="90" r="26" fill={C.green} {...line} />
      <circle cx="126" cy="90" r="26" fill={C.green} {...line} />
      <Eyes l={74} r={126} y={88} big={0.95} />
      <path d="M64 136 Q100 166 136 136" fill="none" {...line} strokeWidth={4.5} />
      <ellipse cx="62" cy="164" rx="24" ry="12" fill={C.lgreen} {...line} />
      <ellipse cx="138" cy="164" rx="24" ry="12" fill={C.lgreen} {...line} />
      <circle cx="86" cy="116" r="3" fill={C.dgreen} /><circle cx="114" cy="116" r="3" fill={C.dgreen} />
      <Lotus x={168} y={158} />
    </>
  );
}
function GenericAnimal() {
  return (
    <>
      <Ground />
      <ellipse cx="70" cy="72" rx="20" ry="26" fill={C.orange} {...line} />
      <ellipse cx="130" cy="72" rx="20" ry="26" fill={C.orange} {...line} />
      <ellipse cx="100" cy="116" rx="50" ry="48" fill={C.yellow} {...line} />
      <Eyes l={80} r={120} y={108} big={0.85} />
      <ellipse cx="100" cy="130" rx="24" ry="16" fill={C.cream} {...line} strokeWidth={4} />
      <ellipse cx="100" cy="124" rx="7" ry="5" fill={O} />
      <Smile y={146} w={18} />
    </>
  );
}

// ── Plants (species crops) ─────────────────────────────────────────────────
function Stem() {
  return <path d="M100 174 C100 150 98 136 100 116" fill="none" stroke={C.dgreen} strokeWidth="8" strokeLinecap="round" />;
}
function Bush({ children, fill = C.green }: { children?: ReactNode; fill?: string }) {
  return (
    <>
      <Ground />
      <Stem />
      <Leaf x={98} y={136} rot={-155} s={0.9} />
      <Leaf x={102} y={142} rot={-25} s={0.9} />
      <circle cx="100" cy="102" r="46" fill={fill} {...line} />
      {children}
    </>
  );
}
function Tree({ children, trunkH = 86, crown = C.green, crownRy = 50 }: { children?: ReactNode; trunkH?: number; crown?: string; crownRy?: number }) {
  const cy = 104 - trunkH * 0.06;
  return (
    <>
      <Ground />
      <path d={`M88 178 C92 150 92 ${150 - trunkH * 0.6} 96 ${150 - trunkH} L104 ${150 - trunkH} C108 ${150 - trunkH * 0.6} 108 150 112 178Z`} fill={C.brown} {...line} />
      <circle cx="100" cy={cy} r="50" fill={crown} {...line} />
      <ellipse cx="100" cy={cy} rx="50" ry={crownRy} fill={crown} {...line} />
      {children}
    </>
  );
}
function RoundFruit({ x, y, r = 12, fill, stem = true }: { x: number; y: number; r?: number; fill: string; stem?: boolean }) {
  return (
    <g>
      {stem && <path d={`M${x} ${y - r + 2} l4 -7`} stroke={C.dbrown} strokeWidth="4" strokeLinecap="round" />}
      <circle cx={x} cy={y} r={r} fill={fill} {...line} strokeWidth={4} />
      <circle cx={x - r * 0.3} cy={y - r * 0.35} r={r * 0.22} fill="#fff" opacity="0.6" />
    </g>
  );
}
function Crop({ kind }: { kind: string }) {
  switch (kind) {
    case "tomato":
      return <Bush><RoundFruit x={82} y={96} r={13} fill={C.red} /><RoundFruit x={112} y={86} r={13} fill={C.red} /><RoundFruit x={108} y={114} r={12} fill={C.red} /><circle cx="100" cy="72" r="5" fill={C.yellow} /></Bush>;
    case "chili":
      return <><Ground /><path d="M100 174 C98 148 96 134 100 112" stroke={C.dgreen} strokeWidth="8" strokeLinecap="round" /><Leaf x={98} y={140} rot={-155} s={0.85} fill={C.dgreen} /><Leaf x={102} y={132} rot={-25} s={0.85} fill={C.dgreen} /><Leaf x={100} y={106} rot={-90} s={0.7} fill={C.green} /><path d="M76 118 C62 142 74 162 88 142 C94 130 88 120 84 116Z" fill={C.red} {...line} strokeWidth={4} /><path d="M112 112 C110 140 124 164 136 142 C142 128 132 118 122 112Z" fill={C.red} {...line} strokeWidth={4} /><path d="M96 122 C92 148 104 168 112 144 C114 132 108 124 104 120Z" fill={C.red} {...line} strokeWidth={4} /><path d="M80 118 l4 -8 M116 112 l4 -8 M98 122 l4 -8" stroke={C.dgreen} strokeWidth="5" strokeLinecap="round" /></>;
    case "eggplant":
      return <><Ground /><path d="M100 174 C98 148 96 134 100 110" stroke={C.dgreen} strokeWidth="9" strokeLinecap="round" /><Leaf x={98} y={142} rot={-150} s={1} /><Leaf x={102} y={136} rot={-30} s={1} /><ellipse cx="92" cy="118" rx="24" ry="32" fill={C.purple} {...line} transform="rotate(-22 92 118)" /><path d="M74 96 C84 86 100 88 108 98 C98 96 88 98 80 108Z" fill={C.dgreen} {...line} strokeWidth={4} /><path d="M74 102 C66 94 64 86 76 88" fill="none" {...line} strokeWidth={4} /><ellipse cx="130" cy="134" rx="14" ry="19" fill={C.violet} {...line} strokeWidth={4} transform="rotate(24 130 134)" /></>;
    case "cucumber":
      return <><Ground /><path d="M100 176 C98 148 96 128 100 104" stroke={C.dgreen} strokeWidth="8" strokeLinecap="round" /><Leaf x={98} y={136} rot={-150} s={0.8} /><Leaf x={102} y={128} rot={-30} s={0.8} /><Leaf x={100} y={104} rot={-90} s={0.55} fill={C.lgreen} /><ellipse cx="116" cy="126" rx="20" ry="42" fill={C.dgreen} {...line} transform="rotate(20 116 126)" /><path d="M112 96 l4 8 M126 104 l4 8 M112 122 l4 8 M126 130 l4 8 M112 146 l4 8" stroke={C.lgreen} strokeWidth="5" strokeLinecap="round" /><circle cx="120" cy="82" r="6" fill={C.yellow} {...line} strokeWidth={3} /></>;
    case "guava":
      return <><Ground /><path d="M88 178 C92 148 92 130 98 112 L104 112 C108 132 108 150 112 178Z" fill={C.brown} {...line} /><circle cx="100" cy="88" r="44" fill={C.green} {...line} /><RoundFruit x={72} y={122} r={17} fill={C.lgreen} /><RoundFruit x={122} y={128} r={16} fill={C.lime} /><RoundFruit x={104} y={84} r={15} fill={C.lgreen} /></>;
    case "basi":
      return <><Ground /><path d="M100 174 L100 112" stroke={C.dgreen} strokeWidth="8" strokeLinecap="round" />{[0, 1, 2, 3].map((i) => <Leaf key={`l${i}`} x={100} y={150 - i * 16} rot={i % 2 ? -160 + i * 8 : -20 - i * 8} s={0.85} fill={i % 2 ? C.green : C.dgreen} />)}<Leaf x={100} y={112} rot={-90} s={0.65} fill={C.lgreen} /><path d="M100 92 C88 74 90 58 100 48 C110 58 112 74 100 92Z" fill={C.pink} {...line} strokeWidth={4} /><circle cx="100" cy="70" r="6" fill={C.cream} /><circle cx="92" cy="84" r="5" fill={C.cream} /><circle cx="108" cy="84" r="5" fill={C.cream} /></>;
    case "okra":
      return <><Ground /><Stem /><Leaf x={96} y={128} rot={-160} s={0.85} /><Leaf x={104} y={126} rot={-20} s={0.85} /><Leaf x={100} y={94} rot={-90} s={0.7} />{[0, 1, 2].map((i) => <path key={i} d={`M${78 + i * 20} 74 l8 26 l8 -26Z`} fill={C.lgreen} {...line} strokeWidth={4} />)}</>;
    case "water_spinach":
      return <><ellipse cx="100" cy="164" rx="62" ry="16" fill={C.blue} opacity="0.45" /><Leaf x={64} y={140} rot={-60} s={0.95} fill={C.green} /><Leaf x={100} y={120} rot={-90} s={1} fill={C.dgreen} /><Leaf x={136} y={140} rot={-120} s={0.95} fill={C.green} /><Leaf x={82} y={98} rot={-100} s={0.9} fill={C.lgreen} /><Leaf x={118} y={98} rot={-80} s={0.9} fill={C.lgreen} /><path d="M100 176 L100 120" stroke={C.dgreen} strokeWidth="6" strokeLinecap="round" /></>;
    case "lettuce":
      return <><Ground />{[0, 45, 90, 135, 180, 225, 270, 315].map((a) => <ellipse key={a} cx="100" cy="90" rx="24" ry="48" fill={C.lgreen} {...line} transform={`rotate(${a} 100 128)`} />)}<circle cx="100" cy="128" r="34" fill={C.lime} {...line} /></>;
    case "cabbage":
      return <><Ground /><circle cx="100" cy="120" r="58" fill={C.green} {...line} /><path d="M58 108 C78 86 122 86 142 108 M66 140 C88 122 118 122 138 140 M90 170 C94 146 108 146 112 170" fill="none" {...line} strokeWidth={4} /><Leaf x={58} y={136} rot={-140} s={0.55} fill={C.lgreen} /><Leaf x={142} y={136} rot={-40} s={0.55} fill={C.lgreen} /></>;
    case "pumpkin":
      return <><Ground /><path d="M100 106 C86 78 84 68 96 62" fill="none" stroke={C.dgreen} strokeWidth="8" strokeLinecap="round" /><Leaf x={102} y={102} rot={-10} s={0.8} fill={C.green} /><ellipse cx="76" cy="138" rx="24" ry="38" fill={C.orange} {...line} /><ellipse cx="124" cy="138" rx="24" ry="38" fill={C.orange} {...line} /><ellipse cx="100" cy="138" rx="28" ry="42" fill={C.orange} {...line} /><path d="M100 60 l0 12" stroke={C.dbrown} strokeWidth="8" strokeLinecap="round" /></>;
    case "lemongrass":
      return <><Ground />{[0, 1, 2, 3, 4, 5].map((i) => <path key={i} d={`M${70 + i * 12} 172 C${60 + i * 14} 130 ${74 + i * 12} 90 ${64 + i * 20} 56`} fill="none" stroke={i % 2 ? C.lgreen : C.green} strokeWidth="10" strokeLinecap="round" />)}<path d="M86 172 C98 140 102 110 96 58" fill="none" stroke={C.lime} strokeWidth="9" strokeLinecap="round" /><ellipse cx="100" cy="172" rx="34" ry="10" fill={C.brown} {...line} /></>;
    case "pineapple":
      return <><Ground /><ellipse cx="100" cy="132" rx="38" ry="46" fill={C.yellow} {...line} />{[0, 1, 2, 3, 4, 5].map((i) => <path key={i} d={`M${70 + i * 12} ${96 + (i % 2) * 12} l-8 20 m8 -20 l8 20`} stroke={C.orange} strokeWidth="4" strokeLinecap="round" />)}<path d="M100 88 C82 64 72 60 68 48 C86 52 96 64 100 80 C98 60 98 46 106 34 C112 50 108 66 104 82 C112 64 126 54 138 50 C130 66 116 76 108 88Z" fill={C.dgreen} {...line} strokeWidth={4} /></>;
    case "watermelon":
      return <><Ground /><ellipse cx="100" cy="124" rx="62" ry="48" fill={C.dgreen} {...line} /><path d="M52 118 C74 104 126 104 148 118 M58 142 C78 132 122 132 142 142" fill="none" stroke={C.lgreen} strokeWidth="8" strokeLinecap="round" /><path d="M100 78 C104 66 112 66 112 76" fill="none" stroke={C.dbrown} strokeWidth="7" strokeLinecap="round" /></>;
    case "long_bean":
      return <><Ground /><path d="M56 176 L56 62 M144 176 L144 62 M56 68 L144 68" stroke={C.brown} strokeWidth="7" strokeLinecap="round" /><path d="M64 160 C80 130 100 110 136 70" fill="none" stroke={C.dgreen} strokeWidth="7" strokeLinecap="round" /><Leaf x={74} y={132} rot={-140} s={0.55} /><Leaf x={116} y={100} rot={-40} s={0.55} /><path d="M96 126 C88 144 98 154 104 136 M118 94 C110 112 120 122 126 104" fill={C.lgreen} {...line} strokeWidth={4} /></>;
    case "taro":
      return <><Ground /><path d="M100 176 C98 154 98 140 100 124" fill="none" stroke={C.green} strokeWidth="9" strokeLinecap="round" /><path d="M100 126 C58 132 40 96 66 74 C86 58 106 80 106 100 C106 116 102 124 100 126Z" fill={C.green} {...line} /><path d="M100 126 C142 132 160 96 134 74 C114 58 94 80 94 100" fill={C.dgreen} {...line} /><path d="M100 126 C100 106 100 94 100 84 M74 82 L100 124 M126 82 L100 124" fill="none" stroke={C.lgreen} strokeWidth="4" strokeLinecap="round" /><ellipse cx="100" cy="166" rx="30" ry="16" fill={C.brown} {...line} /><path d="M100 60 C96 34 100 22 100 16" stroke={C.green} strokeWidth="7" strokeLinecap="round" /></>;
    case "ginger":
      return <><Ground /><path d="M72 170 C56 154 84 146 84 162 C86 136 112 140 108 164 C108 142 134 148 128 164 C140 170 120 184 100 174 C86 184 66 180 72 170Z" fill="#d9a66c" {...line} /><path d="M98 146 C94 118 100 100 100 84" fill="none" stroke={C.dgreen} strokeWidth="8" strokeLinecap="round" /><Leaf x={100} y={94} rot={-110} s={0.7} /><Leaf x={102} y={106} rot={-30} s={0.7} /><Leaf x={96} y={124} rot={-160} s={0.55} /></>;
    case "garlic":
      return <><Ground /><Leaf x={100} y={112} rot={-120} s={0.55} fill={C.dgreen} /><Leaf x={104} y={112} rot={-50} s={0.55} fill={C.green} /><ellipse cx="100" cy="140" rx="42" ry="34" fill={C.white} {...line} /><path d="M72 126 C84 144 84 158 78 172 M128 126 C116 144 116 158 122 172 M100 114 C100 142 100 158 100 174" fill="none" {...line} strokeWidth={4} /><path d="M92 108 C88 98 92 90 98 88 L100 104 C104 90 112 90 110 104 L104 110Z" fill={C.cream} {...line} strokeWidth={4} /></>;
    case "shallot":
      return <><Ground />{[0, 1, 2].map((i) => <g key={i} transform={`translate(${62 + i * 34} ${i === 1 ? 130 : 144})`}><path d="M0 -38 C-10 -22 -12 -8 0 -4 C12 -8 10 -22 0 -38Z" fill={C.green} {...line} strokeWidth={3.5} /><ellipse cx="0" cy="14" rx="19" ry="22" fill={C.purple} {...line} /><path d="M-8 8 l6 14 M8 8 l-6 14" stroke="#6d3fa8" strokeWidth="3" strokeLinecap="round" /></g>)}</>;
    case "dragon_fruit":
      return <><Ground /><path d="M100 176 L100 64 M100 130 C76 122 70 104 74 92 M100 130 C124 122 130 104 126 92 M100 96 C82 88 78 76 82 66 M100 96 C118 88 122 76 118 66" fill="none" stroke={C.green} strokeWidth="12" strokeLinecap="round" /><ellipse cx="100" cy="94" rx="22" ry="26" fill={C.pink} {...line} /><path d="M86 78 l6 8 l8 -12 M114 78 l-6 8 l-8 -12 M84 100 l10 -4 l-2 10 M116 100 l-10 -4 l2 10" fill={C.lgreen} {...line} strokeWidth={3} /></>;
    case "jackfruit":
      return <Tree crown={C.dgreen}><ellipse cx="84" cy="110" rx="21" ry="28" fill={C.lgreen} {...line} strokeWidth={4} /><path d="M72 98 l8 8 M86 92 l4 10 M96 104 l-8 8 M74 116 l8 6 M88 120 l6 -8 M92 108 l-6 6" stroke={C.dgreen} strokeWidth="4" strokeLinecap="round" /><ellipse cx="130" cy="100" rx="15" ry="21" fill={C.lgreen} {...line} strokeWidth={4} transform="rotate(22 130 100)" /></Tree>;
    case "rice":
      return <><ellipse cx="100" cy="166" rx="64" ry="16" fill={C.blue} opacity="0.45" /><path d="M100 172 L100 86" stroke={C.dgreen} strokeWidth="7" strokeLinecap="round" />{[0, 1, 2, 3].map((i) => <Leaf key={i} x={i % 2 ? 100 : 92} y={132 - i * 10} rot={i % 2 ? -35 : -150} s={0.65} fill={C.green} />)}<path d="M100 86 C84 74 78 60 76 46 M100 86 C116 74 122 60 124 46 M100 86 C96 66 96 52 100 38" fill="none" stroke={C.yellow} strokeWidth="6" strokeLinecap="round" />{[86, 96, 106].map((y, i) => <circle key={i} cx={92 + i * 6} cy={y} r="5" fill={C.yellow} {...line} strokeWidth={3} />)}</>;
    case "corn":
      return <><Ground /><path d="M100 176 L100 44" stroke={C.dgreen} strokeWidth="9" strokeLinecap="round" /><Leaf x={100} y={126} rot={-150} s={0.85} /><Leaf x={100} y={100} rot={-30} s={0.85} /><Leaf x={100} y={74} rot={-150} s={0.7} /><ellipse cx="112" cy="102" rx="18" ry="34" fill={C.yellow} {...line} transform="rotate(20 112 102)" /><path d="M106 130 C94 144 88 152 88 160 C104 156 118 150 122 134" fill={C.lgreen} {...line} strokeWidth={4} /><path d="M92 108 l2 18 M104 104 l2 20 M116 96 l2 18" stroke={C.orange} strokeWidth="4" strokeLinecap="round" /></>;
    case "mango":
      return <Tree><ellipse cx="80" cy="112" rx="19" ry="26" fill={C.yellow} {...line} strokeWidth={4} transform="rotate(-22 80 112)" /><ellipse cx="118" cy="96" rx="18" ry="25" fill={C.orange} {...line} strokeWidth={4} transform="rotate(24 118 96)" /><ellipse cx="102" cy="132" rx="15" ry="21" fill={C.yellow} {...line} strokeWidth={4} transform="rotate(8 102 132)" /></Tree>;
    case "banana":
      return <><Ground /><path d="M92 176 C92 132 96 104 100 74" stroke={C.lgreen} strokeWidth="16" strokeLinecap="round" /><Leaf x={100} y={80} rot={-125} s={0.9} fill={C.green} /><Leaf x={100} y={80} rot={-20} s={0.9} fill={C.dgreen} /><Leaf x={100} y={78} rot={-75} s={0.7} fill={C.lgreen} /><path d="M100 116 C110 140 134 144 154 134 C138 150 112 152 102 132Z" fill={C.lgreen} {...line} strokeWidth={4} /><g transform="translate(102 132) rotate(28)"><ellipse cx="0" cy="0" rx="10" ry="17" fill={C.yellow} {...line} strokeWidth={4} /><ellipse cx="12" cy="4" rx="10" ry="17" fill={C.yellow} {...line} strokeWidth={4} /><ellipse cx="5" cy="14" rx="10" ry="17" fill={C.yellow} {...line} strokeWidth={4} /></g></>;
    case "papaya":
      return <><Ground /><path d="M100 176 C98 140 100 112 101 84" stroke={C.brown} strokeWidth="11" strokeLinecap="round" /><Leaf x={100} y={86} rot={-145} s={0.85} /><Leaf x={100} y={86} rot={-35} s={0.85} /><Leaf x={100} y={76} rot={-90} s={0.7} fill={C.dgreen} /><ellipse cx="122" cy="126" rx="18" ry="30" fill={C.lgreen} {...line} transform="rotate(20 122 126)" /><ellipse cx="80" cy="108" rx="13" ry="23" fill={C.yellow} {...line} transform="rotate(-18 80 108)" /></>;
    case "longan":
      return <Tree crown={C.dgreen}><RoundFruit x={74} y={110} r={12} fill={C.brown} /><RoundFruit x={94} y={94} r={12} fill={C.brown} /><RoundFruit x={114} y={110} r={12} fill={C.brown} /><RoundFruit x={130} y={92} r={12} fill={C.brown} /><RoundFruit x={94} y={122} r={12} fill={C.brown} /><RoundFruit x={114} y={130} r={11} fill={C.brown} /></Tree>;
    case "cassava":
      return <><Ground /><path d="M100 176 C98 144 96 120 100 100" stroke={C.brown} strokeWidth="9" strokeLinecap="round" />{[0, 1, 2, 3, 4].map((i) => <Leaf key={i} x={100} y={98} rot={-150 + i * 30} s={0.62} fill={i % 2 ? C.green : C.dgreen} />)}<path d="M82 170 C74 184 94 188 96 172 M110 170 C118 184 132 178 124 164" fill="#c98d55" {...line} strokeWidth={4} /></>;
    case "sugarcane":
      return <><Ground /><path d="M72 176 L68 44 M100 176 L100 38 M128 176 L132 50" stroke={C.green} strokeWidth="13" strokeLinecap="round" />{[[70, 64], [100, 58], [132, 70], [100, 88], [72, 90], [130, 96]].map(([x, y], i) => <path key={i} d={`M${x - 7} ${y} l14 0`} stroke={C.dgreen} strokeWidth="4" />)}<path d="M126 56 C142 44 154 48 156 58 C144 64 134 64 128 62" fill={C.lgreen} {...line} strokeWidth={4} /></>;
    case "sweet_basil":
    case "thai_basil": {
      const flower = kind === "thai_basil" ? C.purple : C.white;
      return (
        <>
          <Ground />
          <path d="M100 176 C98 146 96 122 100 96" fill="none" stroke={C.dgreen} strokeWidth="8" strokeLinecap="round" />
          <Leaf x={96} y={150} rot={-155} s={0.85} />
          <Leaf x={104} y={146} rot={-25} s={0.85} fill={C.lgreen} />
          <Leaf x={94} y={128} rot={-165} s={0.9} fill={C.lgreen} />
          <Leaf x={106} y={124} rot={-15} s={0.9} />
          <Leaf x={96} y={108} rot={-150} s={0.8} />
          <Leaf x={104} y={104} rot={-30} s={0.8} fill={C.lgreen} />
          <path
            d="M100 100 C98 82 96 66 100 42"
            fill="none"
            stroke={kind === "thai_basil" ? C.purple : C.green}
            strokeWidth="8"
            strokeLinecap="round"
          />
          {[0, 1, 2, 3].map((i) => (
            <g key={i}>
              <ellipse
                cx={100 + (i % 2 ? 10 : -10)}
                cy={86 - i * 11}
                rx="9"
                ry="7"
                fill={flower}
                {...line}
                strokeWidth={3.5}
              />
              <circle cx="100" cy={84 - i * 11} r="4" fill={kind === "thai_basil" ? C.pink : C.yellow} />
            </g>
          ))}
          <circle cx="100" cy="42" r="7" fill={flower} {...line} strokeWidth={3.5} />
        </>
      );
    }
    default:
      return <GenericPlant />;
  }
}
function GenericPlant() {
  return <><Ground /><Stem /><Leaf x={96} y={130} rot={-150} s={0.95} /><Leaf x={104} y={124} rot={-30} s={0.95} /><Leaf x={100} y={98} rot={-90} s={0.85} fill={C.lgreen} /><circle cx="100" cy="86" r="9" fill={C.pink} {...line} strokeWidth={4} /></>;
}

// ── Places and gear ────────────────────────────────────────────────────────
function Pond() {
  return <><ellipse cx="100" cy="122" rx="70" ry="46" fill={C.blue} {...line} /><ellipse cx="100" cy="122" rx="52" ry="31" fill="#9edcf2" /><path d="M64 120 q12 -8 24 0 M108 134 q12 -8 24 0" fill="none" stroke="#fff" strokeWidth="4" strokeLinecap="round" /><Leaf x={82} y={106} rot={-20} s={0.5} fill={C.green} /><ellipse cx="136" cy="152" rx="26" ry="9" fill={C.green} {...line} strokeWidth={4} /><Lotus x={152} y={142} /></>;
}
function Field() {
  return <><path d="M34 150 C50 74 150 74 166 150Z" fill={C.lgreen} {...line} /><path d="M56 130 C74 108 126 108 144 130 M48 144 C70 120 130 120 152 144" fill="none" stroke={C.green} strokeWidth="6" strokeLinecap="round" />{[0, 1, 2, 3, 4].map((i) => <path key={i} d={`M${72 + i * 14} 138 l0 -24`} stroke={C.dgreen} strokeWidth="5" strokeLinecap="round" />)}<circle cx="150" cy="58" r="18" fill={C.yellow} {...line} strokeWidth={4} /></>;
}
function Greenhouse() {
  return <><path d="M38 170 L38 96 C38 52 78 38 100 38 C122 38 162 52 162 96 L162 170Z" fill="#dff4f5" {...line} /><path d="M100 38 L100 170 M38 104 L162 104 M68 170 L68 60 M132 170 L132 60" stroke={C.dblue} strokeWidth="4" opacity="0.6" /><rect x="84" y="120" width="32" height="50" fill={C.green} {...line} strokeWidth={4} /><Leaf x={72} y={148} rot={-140} s={0.4} fill={C.lgreen} /><Leaf x={128} y={148} rot={-40} s={0.4} fill={C.lgreen} /></>;
}
function Building() {
  return <><rect x="42" y="96" width="116" height="74" fill={C.cream} {...line} /><path d="M26 98 L100 42 L174 98Z" fill={C.red} {...line} /><rect x="84" y="122" width="32" height="48" fill={C.brown} {...line} strokeWidth={4} /><rect x="56" y="114" width="18" height="18" fill={C.blue} {...line} strokeWidth={3.5} /><rect x="126" y="114" width="18" height="18" fill={C.blue} {...line} strokeWidth={3.5} /><path d="M120 42 L120 68 L136 62 L120 58" fill={C.yellow} {...line} strokeWidth={4} /></>;
}
function Tractor() {
  return <><path d="M44 140 L50 98 L96 98 L112 122 L160 122 L160 140Z" fill={C.green} {...line} /><path d="M64 98 L64 70 L96 70 L104 98" fill={C.lgreen} {...line} strokeWidth={4} /><path d="M120 122 L120 86 L162 86 L166 122" fill={C.green} {...line} strokeWidth={4} /><circle cx="68" cy="142" r="28" fill={C.dgray} {...line} /><circle cx="68" cy="142" r="12" fill={C.yellow} {...line} strokeWidth={4} /><circle cx="148" cy="146" r="20" fill={C.dgray} {...line} /><circle cx="148" cy="146" r="8" fill={C.yellow} {...line} strokeWidth={4} /><path d="M118 70 L122 54" stroke={C.dgray} strokeWidth="6" strokeLinecap="round" /></>;
}
function Pickup() {
  return <><path d="M36 138 L40 104 L84 104 L94 80 L144 80 L156 108 L164 108 L164 138Z" fill={C.blue} {...line} /><path d="M98 90 L138 90 L146 108 L98 108Z" fill="#d4eef8" {...line} strokeWidth={4} /><circle cx="66" cy="140" r="21" fill={C.dgray} {...line} /><circle cx="66" cy="140" r="8" fill={C.gray} /><circle cx="138" cy="140" r="21" fill={C.dgray} {...line} /><circle cx="138" cy="140" r="8" fill={C.gray} /><rect x="52" y="96" width="24" height="14" fill={C.yellow} {...line} strokeWidth={3.5} /></>;
}
function Motorbike() {
  return <><circle cx="60" cy="142" r="24" fill={C.dgray} {...line} /><circle cx="140" cy="142" r="24" fill={C.dgray} {...line} /><circle cx="60" cy="142" r="8" fill={C.gray} /><circle cx="140" cy="142" r="8" fill={C.gray} /><path d="M60 142 L84 116 L120 116 L140 142 M84 116 L74 96 M120 116 L132 94 L146 94" fill="none" {...line} strokeWidth={7} /><path d="M78 110 L118 110 L126 124 L74 124Z" fill={C.red} {...line} strokeWidth={4} /><rect x="84" y="84" width="38" height="16" rx="8" fill={C.brown} {...line} strokeWidth={4} /></>;
}
function Pump() {
  return <><rect x="54" y="104" width="84" height="64" rx="12" fill={C.dblue} {...line} /><rect x="72" y="70" width="48" height="38" rx="10" fill={C.blue} {...line} /><path d="M100 70 L100 56 L136 56 L136 90" fill="none" {...line} strokeWidth={9} /><circle cx="138" cy="110" r="20" fill={C.cream} {...line} /><path d="M138 96 L138 110 L148 116" fill="none" {...line} strokeWidth={4} /><path d="M70 150 q10 -10 20 0 q10 10 20 0" fill="none" stroke={C.blue} strokeWidth="5" strokeLinecap="round" /></>;
}
function Tank() {
  return <><path d="M64 84 L64 160 C64 176 136 176 136 160 L136 84Z" fill={C.blue} {...line} /><ellipse cx="100" cy="84" rx="36" ry="14" fill="#b9e9f7" {...line} /><path d="M66 116 L134 116 M66 140 L134 140" stroke={C.dblue} strokeWidth="4" opacity="0.5" /><path d="M72 84 L66 60 M128 84 L134 60 M66 60 L134 60" fill="none" {...line} strokeWidth={5} /><path d="M100 150 q-8 10 -8 16 a8 8 0 0 0 16 0 q0 -6 -8 -16Z" fill={C.white} {...line} strokeWidth={3} /></>;
}
function Solar() {
  return <><path d="M100 128 L100 168 M72 170 L128 170" stroke={C.dgray} strokeWidth="9" strokeLinecap="round" /><path d="M40 68 L146 68 L130 130 L56 130Z" fill={C.dblue} {...line} /><path d="M70 68 L74 130 M94 68 L94 130 M118 68 L112 130 M48 88 L138 88 M52 110 L134 110" stroke="#9cd3f0" strokeWidth="4" /><circle cx="160" cy="52" r="16" fill={C.yellow} {...line} strokeWidth={4} /><path d="M160 26 l0 6 M178 34 l-5 5 M188 52 l-6 0 M142 34 l5 5" stroke={C.yellow} strokeWidth="5" strokeLinecap="round" /></>;
}
function Feeder() {
  return <><path d="M58 150 L70 88 L130 88 L142 150Z" fill={C.brown} {...line} /><path d="M58 150 L142 150 L134 128 L66 128Z" fill={C.orange} {...line} /><path d="M78 88 C76 62 124 62 122 88" fill="none" {...line} strokeWidth="7" /><circle cx="84" cy="136" r="6" fill={C.yellow} {...line} strokeWidth={3} /><circle cx="100" cy="140" r="6" fill={C.yellow} {...line} strokeWidth={3} /><circle cx="116" cy="136" r="6" fill={C.yellow} {...line} strokeWidth={3} /></>;
}
function Fuel() {
  return (
    <>
      <Ground />
      {/* Jerrycan body */}
      <rect x="54" y="70" width="94" height="108" rx="14" fill={C.red} {...line} />
      {/* Handle on top */}
      <path d="M76 70 C76 42 126 42 126 70" fill="none" {...line} strokeWidth={10} />
      {/* Spout on top right */}
      <path d="M130 80 L158 54 L170 68 L146 90Z" fill={C.dgray} {...line} strokeWidth={4} />
      <path d="M156 56 L164 48" {...line} strokeWidth={5} />
      {/* Label with a fuel drop */}
      <rect x="78" y="96" width="46" height="50" rx="7" fill={C.cream} {...line} strokeWidth={4} />
      <path d="M101 106 C92 120 92 130 101 135 C110 130 110 120 101 106Z" fill={C.yellow} {...line} strokeWidth={3.5} />
      {/* Cap and base line */}
      <rect x="116" y="76" width="18" height="12" rx="3" fill={C.dgray} {...line} strokeWidth={3.5} />
      <path d="M72 162 L130 162" stroke={C.dbrown} strokeWidth="6" strokeLinecap="round" />
    </>
  );
}
function Store() {
  return <><rect x="42" y="90" width="116" height="82" fill={C.yellow} {...line} /><path d="M30 90 L100 52 L170 90Z" fill={C.red} {...line} /><rect x="62" y="112" width="34" height="60" fill={C.dbrown} {...line} strokeWidth={4} /><rect x="108" y="112" width="34" height="34" fill={C.blue} {...line} strokeWidth={4} /><path d="M108 146 L142 146 M125 112 L125 146" stroke={O} strokeWidth="4" /><circle cx="90" cy="138" r="3.5" fill={C.yellow} /></>;
}

const PICS: Record<string, () => ReactNode> = {
  chicken: () => <Chicken />,
  layer: () => <Chicken egg />,
  broiler: () => <Chicken plump />,
  duck: () => <Duck />,
  muscovy: () => <Duck muscovy />,
  quail: () => <Quail />,
  goat: () => <Goat />,
  cow: () => <Cow />,
  buffalo: () => <Buffalo />,
  pig: () => <Pig />,
  rabbit: () => <Rabbit />,
  catfish: () => <Fish cat />,
  tilapia: () => <Tilapia />,
  frog: () => <Frog />,
  animal: () => <GenericAnimal />,
  tomato: () => <Crop kind="tomato" />,
  chili: () => <Crop kind="chili" />,
  eggplant: () => <Crop kind="eggplant" />,
  cucumber: () => <Crop kind="cucumber" />,
  basil: () => <Crop kind="sweet_basil" />,
  sweet_basil: () => <Crop kind="sweet_basil" />,
  thai_basil: () => <Crop kind="thai_basil" />,
  okra: () => <Crop kind="okra" />,
  water_spinach: () => <Crop kind="water_spinach" />,
  lettuce: () => <Crop kind="lettuce" />,
  cabbage: () => <Crop kind="cabbage" />,
  pumpkin: () => <Crop kind="pumpkin" />,
  lemongrass: () => <Crop kind="lemongrass" />,
  pineapple: () => <Crop kind="pineapple" />,
  watermelon: () => <Crop kind="watermelon" />,
  long_bean: () => <Crop kind="long_bean" />,
  taro: () => <Crop kind="taro" />,
  ginger: () => <Crop kind="ginger" />,
  garlic: () => <Crop kind="garlic" />,
  shallot: () => <Crop kind="shallot" />,
  dragon_fruit: () => <Crop kind="dragon_fruit" />,
  jackfruit: () => <Crop kind="jackfruit" />,
  rice: () => <Crop kind="rice" />,
  corn: () => <Crop kind="corn" />,
  mango: () => <Crop kind="mango" />,
  banana: () => <Crop kind="banana" />,
  papaya: () => <Crop kind="papaya" />,
  guava: () => <Crop kind="guava" />,
  longan: () => <Crop kind="longan" />,
  cassava: () => <Crop kind="cassava" />,
  sugarcane: () => <Crop kind="sugarcane" />,
  plant: () => <GenericPlant />,
  pond: () => <Pond />,
  field: () => <Field />,
  greenhouse: () => <Greenhouse />,
  building: () => <Building />,
  tractor: () => <Tractor />,
  pickup: () => <Pickup />,
  motorbike: () => <Motorbike />,
  pump: () => <Pump />,
  tank: () => <Tank />,
  solar: () => <Solar />,
  feeder: () => <Feeder />,
  fuel: () => <Fuel />,
  store: () => <Store />,
};

// EN/TH names from species_care.json plus common words people type in item names.
const ALIASES: Record<string, string> = {
  // Animals, including the care list keys and English/Thai names.
  chicken: "chicken", layer: "layer", hen: "layer", hens: "layer", broiler: "broiler",
  "ไก่": "chicken", "ไก่ไข่": "layer", "แม่ไก่": "layer", "ไก่เนื้อ": "broiler",
  duck: "duck", "เป็ด": "duck", "เป็ดเนื้อ": "duck", muscovy: "muscovy", "เป็ดเทศ": "muscovy",
  quail: "quail", "นกกระทา": "quail", goat: "goat", goats: "goat", "แพะ": "goat",
  cow: "cow", cattle: "cow", beef: "cow", "beef_cattle": "cow", "beef cattle": "cow", "วัว": "cow", "วัวเนื้อ": "cow",
  buffalo: "buffalo", "water buffalo": "buffalo", "ควาย": "buffalo",
  pig: "pig", swine: "pig", "หมู": "pig", "หมูขุน": "pig",
  rabbit: "rabbit", rabbits: "rabbit", "กระต่าย": "rabbit",
  catfish: "catfish", "ปลาดุก": "catfish", tilapia: "tilapia", "ปลานิล": "tilapia",
  frog: "frog", "กบ": "frog",
  // Crops and trees.
  tomato: "tomato", tomatoes: "tomato", "มะเขือเทศ": "tomato",
  chili: "chili", chilli: "chili", pepper: "chili", "พริก": "chili", "พริกขี้หนู": "chili",
  eggplant: "eggplant", "มะเขือ": "eggplant", "มะเขือยาว": "eggplant",
  cucumber: "cucumber", "แตงกวา": "cucumber",
  basil: "basil", sweet_basil: "sweet_basil", thai_basil: "thai_basil",
  "sweet basil": "sweet_basil", "thai basil": "thai_basil", "holy basil": "sweet_basil", "กะเพรา": "sweet_basil", "โหระพา": "thai_basil",
  okra: "okra", "กระเจี๊ยบ": "okra", "กระเจี๊ยบเขียว": "okra",
  water_spinach: "water_spinach", "water spinach": "water_spinach", "morning glory": "water_spinach", "ผักบุ้ง": "water_spinach", "ผักบุ้งจีน": "water_spinach",
  lettuce: "lettuce", "ผักกาดหอม": "lettuce", cabbage: "cabbage", "กะหล่ำปลี": "cabbage",
  pumpkin: "pumpkin", "ฟักทอง": "pumpkin", lemongrass: "lemongrass", "ตะไคร้": "lemongrass",
  pineapple: "pineapple", "สับปะรด": "pineapple", watermelon: "watermelon", "แตงโม": "watermelon",
  long_bean: "long_bean", "long bean": "long_bean", "ถั่วฝักยาว": "long_bean",
  taro: "taro", colocasia: "taro", "เผือก": "taro", ginger: "ginger", "ขิง": "ginger",
  garlic: "garlic", "กระเทียม": "garlic", shallot: "shallot", "หอมแดง": "shallot",
  dragon_fruit: "dragon_fruit", "dragon fruit": "dragon_fruit", pitaya: "dragon_fruit", "แก้วมังกร": "dragon_fruit",
  jackfruit: "jackfruit", "ขนุน": "jackfruit",
  rice: "rice", paddy: "rice", "ข้าว": "rice", "ข้าวนา": "rice", "ข้าวหอมมะลิ": "rice",
  corn: "corn", maize: "corn", "sweet corn": "corn", "ข้าวโพด": "corn",
  mango: "mango", "มะม่วง": "mango", banana: "banana", bananas: "banana", "กล้วย": "banana",
  papaya: "papaya", "มะละกอ": "papaya", guava: "guava", "ฝรั่ง": "guava", longan: "longan", "ลำไย": "longan",
  cassava: "cassava", tapioca: "cassava", "มันสำปะหลัง": "cassava", sugarcane: "sugarcane", "อ้อย": "sugarcane",
  fuel: "fuel", diesel: "fuel", petrol: "fuel", gasoline: "fuel", benzine: "fuel", "น้ำมัน": "fuel", "ดีเซล": "fuel", "เบนซิน": "fuel",
  // Places and gear.
  pond: "pond", "บ่อ": "pond", "บ่อปลา": "pond", "สระ": "pond", field: "field", "แปลง": "field", "นา": "field", "ทุ่งนา": "field",
  greenhouse: "greenhouse", "เรือนกระจก": "greenhouse",
  building: "building", barn: "building", shed: "building", "โรงเรือน": "building", "โรงนา": "building", "บ้าน": "building",
  tractor: "tractor", "รถแทรกเตอร์": "tractor", pickup: "pickup", "รถกระบะ": "pickup",
  motorbike: "motorbike", motorcycle: "motorbike", "รถจักรยานยนต์": "motorbike", "มอเตอร์ไซค์": "motorbike",
  pump: "pump", "water pump": "pump", "ปั๊ม": "pump", "ปั๊มน้ำ": "pump", tank: "tank", "ถัง": "tank", "ถังน้ำ": "tank",
  solar: "solar", "โซลาร์": "solar", "โซล่า": "solar", "เซลล์แสงอาทิตย์": "solar",
  feeder: "feeder", "รางอาหาร": "feeder", store: "store", warehouse: "store", "โกดัง": "store", "คลัง": "store", "ร้าน": "store",
};
const ALIAS_KEYS = Object.keys(ALIASES).sort((a, b) => b.length - a.length);
const GEAR_KEYS = new Set(["tractor", "pickup", "motorbike", "pump", "tank", "solar", "feeder"]);

function detailSpeciesValues(item: PictureItem): string[] {
  const out: string[] = [];
  const walk = (v: unknown, depth = 0) => {
    if (depth > 4 || v == null || typeof v !== "object") return;
    if (Array.isArray(v)) {
      v.forEach((x) => walk(x, depth + 1));
      return;
    }
    for (const [k, x] of Object.entries(v as Record<string, unknown>)) {
      if (
        /^(species|species_en|speciesEn|equipment_type|equipmentType|category|kind|subtype|variety)$/i.test(k) &&
        typeof x === "string"
      ) {
        out.push(x);
      } else if (typeof x === "object") walk(x, depth + 1);
    }
  };
  walk(item.details);
  return out;
}

function findAlias(text: string, exactOnly = false): string | null {
  const t = text.toLowerCase().trim();
  if (!t) return null;
  if (exactOnly) {
    for (const key of ALIAS_KEYS) if (t === key) return ALIASES[key];
    return null;
  }
  for (const key of ALIAS_KEYS) if (key.length >= 2 && t.includes(key)) return ALIASES[key];
  return null;
}

export interface PictureItem {
  type: string;
  name: string;
  name_th?: string | null;
  photo_id?: string | null;
  details?: unknown;
}

export function pictureKey(item: PictureItem): string {
  const type = (item.type || "").toLowerCase();
  const nameText = `${item.name ?? ""} ${item.name_th ?? ""}`;
  const detailVals = detailSpeciesValues(item);
  const detailsText = detailVals.join(" ");

  if (type === "inventory") {
    const inv = `${nameText} ${detailsText}`.toLowerCase();
    if (/(fuel|diesel|petrol|gasoline|benzine|น้ำมัน|ดีเซล|เบนซิน)/.test(inv)) return "fuel";
    return "store";
  }
  if (type === "water") return "pond";
  if (type === "land") {
    const t = `${nameText} ${detailsText}`.toLowerCase();
    if (/(pond|บ่อ|สระ)/.test(t)) return "pond";
    if (/(greenhouse|เรือนกระจก)/.test(t)) return "greenhouse";
    return "field";
  }
  if (type === "structure") return "building";

  if (type === "equipment") {
    const hit = findAlias(detailsText) ?? findAlias(nameText);
    if (hit && GEAR_KEYS.has(hit)) return hit;
    return "tractor";
  }

  if (type === "animal" || type === "group") {
    const nm = nameText.toLowerCase();
    if (/\b(layer|hen|hens)\b|แม่ไก่|ไก่ไข่/.test(nm)) return "layer";
    if (/\bbroiler\b|ไก่เนื้อ/.test(nm)) return "broiler";
    if (/\bmuscovy\b|เป็ดเทศ/.test(nm)) return "muscovy";
  }

  for (const v of detailVals) {
    const hit = findAlias(v, true) ?? findAlias(v);
    if (hit) return hit;
  }
  const nameHit = findAlias(nameText);
  if (nameHit) return nameHit;
  const detailHit = findAlias(detailsText);
  if (detailHit) return detailHit;
  if (type === "animal" || type === "group") return "animal";
  if (type === "plant") return "plant";
  return "store";
}

export function ItemPicture({ item, size = 96, className = "", rounded = true }: { item: PictureItem; size?: number | string; className?: string; rounded?: boolean }) {
  const style = { width: size, height: size, borderRadius: rounded ? "16%" : 0 };
  const cls = `item-pic ${className}`.trim();
  const [missing, setMissing] = useState(""); // a photo that cannot be shown gives way to the drawing
  if (item.photo_id && item.photo_id !== missing) {
    return (
      <span className={cls} style={style} role="img" aria-label={itemName({ name: item.name, name_th: item.name_th ?? null }, "en")}>
        <Photo id={item.photo_id} onMissing={() => setMissing(item.photo_id ?? "")} />
      </span>
    );
  }
  const key = pictureKey(item);
  const draw = PICS[key] ?? PICS.animal;
  return (
    <span className={cls} style={style} role="img" aria-label={itemName({ name: item.name, name_th: item.name_th ?? null }, "en")}>
      <svg viewBox="0 0 200 200" width="100%" height="100%" focusable="false" aria-hidden>
        <circle cx="100" cy="100" r="94" fill="#eef4e2" stroke="var(--primary)" strokeWidth="5" />
        <circle cx="100" cy="100" r="84" fill="#f7f9ef" opacity="0.7" />
        {draw()}
      </svg>
    </span>
  );
}

export const PICTURE_KEYS = Object.keys(PICS);
