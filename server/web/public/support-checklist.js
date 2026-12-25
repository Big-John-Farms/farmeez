// Offline-only checklist: no network requests. Ticks and language stay in localStorage.
// Checked on the date below; always confirm with the office.
const CHECKED_ON = "2026-12-19";
const TODAY = new Date();
const todayIso = TODAY.getFullYear() + "-" + String(TODAY.getMonth()+1).padStart(2,"0") + "-" + String(TODAY.getDate()).padStart(2,"0");
const ENTRIES = [
  {
    id: "farmer-registration",
    category: "farmer",
    title: { en: "Farmer registration 2026/27", th: "ทะเบียนเกษตรกร 2026/27" },
    source: "agency", sourceLabel: { en: "Agency / department reporting window", th: "ประกาศหน่วยงาน/กรม" },
    benefit: { en: "Needed for many support measures; reporting windows are announced after planting.", th: "ใช้ประกอบสิทธิ์หลายมาตรการ รอบการแจ้งขึ้นทะเบียนจะประกาศตามช่วงเพาะปลูก" },
    who: { en: "Farmers updating their registration after planting.", th: "เกษตรกรที่ต้องปรับปรุงทะเบียนหลังเพาะปลูก" },
    deadline: null,
    note: { en: "Confirm the reporting window and papers with your district agriculture office or Farmbook.", th: "ตรวจสอบรอบและเอกสารกับสำนักงานเกษตรอำเภอหรือ Farmbook" },
    link: "https://efarmer.doae.go.th",
    linkLabel: { en: "efarmer.doae.go.th", th: "efarmer.doae.go.th" },
    papers: [
      { en: "ID card (original)", th: "บัตรประชาชน (ตัวจริง)" },
      { en: "Updated farmer registration book", th: "สมุดทะเบียนเกษตรกรที่ปรับปรุงแล้ว" },
      { en: "Land title / land use document", th: "โฉนด/เอกสารสิทธิ์ที่ดิน" },
      { en: "Crop, area and planting date list", th: "รายการพืช พื้นที่ และวันเพาะปลูก" },
      { en: "Farm summary from Farmeez records", th: "สรุปข้อมูลฟาร์มจาก Farmeez" },
    ],
  },
  {
    id: "household-solar",
    category: "solar",
    title: { en: "Household solar support", th: "สนับสนุนโซลาร์บ้านอยู่อาศัย" },
    source: "official", sourceLabel: { en: "Official agency page (PEA / MEA)", th: "หน้าทางการ (PEA / MEA)" },
    benefit: { en: "Up to ฿75,000 of actual cost, 3–10 kWp, new panels; not combined with the solar tax deduction.", th: "สูงสุด ฿75,000 ตามค่าใช้จ่ายจริง 3–10 kWp แผงใหม่ ใช้ร่วมกับลดหย่อนภาษีโซลาร์ไม่ได้" },
    who: { en: "Thai individual on a residential meter; the name on the bill must match.", th: "บุคคลธรรมดาไทย มิเตอร์บ้านพักอาศัย ชื่อในบิลต้องตรงกัน" },
    deadline: "2027-03-31",
    note: { en: "Register by 31 Mar 2027; connection request by 31 Aug 2027; finish by 30 Sep 2027. Check approved equipment and meter rules before buying.", th: "ลงทะเบียนภายใน 31 มี.ค. 2027 ขอเชื่อมต่อภายใน 31 ส.ค. 2027 แล้วเสร็จภายใน 30 ก.ย. 2027 ตรวจสอบอุปกรณ์และเงื่อนไขมิเตอร์ก่อนซื้อ" },
    link: "https://peoplesolar.pea.co.th",
    linkLabel: { en: "peoplesolar.pea.co.th / peoplesolar.mea.or.th", th: "peoplesolar.pea.co.th / peoplesolar.mea.or.th" },
    papers: [
      { en: "ID card (original)", th: "บัตรประชาชน (ตัวจริง)" },
      { en: "House registration / utility bill with the applicant's name", th: "ทะเบียนบ้าน/บิลค่าไฟที่ตรงชื่อผู้ขอ" },
      { en: "Meter and installation details", th: "รายละเอียดมิเตอร์และระบบติดตั้ง" },
      { en: "Quotation / equipment list from installer", th: "ใบเสนอราคา/รายการอุปกรณ์จากผู้ติดตั้ง" },
      { en: "Farm summary is not required; keep household documents ready", th: "ไม่ต้องใช้สรุปฟาร์ม แต่เตรียมเอกสารบ้านให้พร้อม" },
    ],
  },
  {
    id: "solar-pumps",
    category: "solar",
    title: { en: "Solar water pumps (Energy Conservation Fund)", th: "สูบน้ำโซลาร์ (กองทุนอนุรักษ์พลังงาน)" },
    source: "agency", sourceLabel: { en: "Agency report / programme notice", th: "ข่าวหน่วยงาน/ประกาศโครงการ" },
    benefit: { en: "Group applications through a local government or agency, often sharing the cost (3-year plan; amounts vary).", th: "กลุ่มยื่นผ่านหน่วยงานท้องถิ่นหรือหน่วยงานรัฐ มักร่วมสมทบค่าใช้จ่าย (แผน 3 ปี วงเงินแตกต่างกัน)" },
    who: { en: "Farmer groups applying through a local agency.", th: "กลุ่มเกษตรกรที่ยื่นผ่านหน่วยงานท้องถิ่น" },
    deadline: null,
    note: { en: "The 2026 round closed 16 Mar 2026; no 2027 date was found on 19 Dec 2026. Ask your local office before preparing a group application.", th: "รอบปี 2026 ปิดเมื่อ 16 มี.ค. 2026 ยังไม่พบวันเปิดรอบปี 2027 ณ 19 ธ.ค. 2026 สอบถามหน่วยงานท้องถิ่นก่อนเตรียมเรื่อง" },
    link: "",
    linkLabel: { en: "Ask your district / local agency", th: "สอบถามอำเภอ/หน่วยงานท้องถิ่น" },
    papers: [
      { en: "Group member list and agreement", th: "รายชื่อสมาชิกกลุ่มและข้อตกลง" },
      { en: "Pump use details (hours, water, area)", th: "รายละเอียดการใช้งานปั๊ม (ชั่วโมง น้ำ พื้นที่)" },
      { en: "Quotation / system size", th: "ใบเสนอราคา/ขนาดระบบ" },
      { en: "Land or pond documents", th: "เอกสารที่ดินหรือบ่อน้ำ" },
    ],
  },
  {
    id: "baac-bcg",
    category: "records",
    title: { en: "BAAC BCG loan", th: "สินเชื่อ BCG ธ.ก.ส." },
    source: "news", sourceLabel: { en: "Agency report / news (confirm with BAAC)", th: "ข่าว/หน่วยงาน (ตรวจสอบกับ ธ.ก.ส.)" },
    benefit: { en: "฿35,000M programme to 31 Mar 2028 for farmers, groups and co-ops; lower rate with certification (confirm current rules with BAAC).", th: "วงเงิน ฿35,000 ล้าน ถึง 31 มี.ค. 2028 สำหรับเกษตรกร กลุ่ม และสหกรณ์ ดอกเบี้ยต่ำลงเมื่อมีการรับรอง (ตรวจสอบเงื่อนไขกับ ธ.ก.ส.)" },
    who: { en: "Farmers, farmer groups and co-operatives.", th: "เกษตรกร กลุ่มเกษตรกร และสหกรณ์" },
    deadline: "2028-03-31",
    note: { en: "A farm summary and records help the bank see the farm; this is a loan, not income.", th: "สรุปฟาร์มและบันทึกช่วยให้ธนาคารเห็นข้อมูลฟาร์ม เงินกู้ไม่ใช่รายได้" },
    link: "https://www.baac.or.th",
    linkLabel: { en: "baac.or.th", th: "baac.or.th" },
    papers: [
      { en: "ID card (original)", th: "บัตรประชาชน (ตัวจริง)" },
      { en: "Farmer registration / land documents", th: "ทะเบียนเกษตรกร/เอกสารที่ดิน" },
      { en: "Farm records summary (income, expense, harvest, sales)", th: "สรุปข้อมูลฟาร์ม (รายรับ รายจ่าย ผลผลิต ยอดขาย)" },
      { en: "Bank passbook / account details", th: "สมุดบัญชีธนาคาร/รายละเอียดบัญชี" },
      { en: "Project or purchase plan", th: "แผนโครงการหรือแผนจัดซื้อ" },
    ],
  },
  {
    id: "baac-fertilizer",
    category: "records",
    title: { en: "BAAC fertilizer and crop measures 2026/27", th: "มาตรการปุ๋ยและพืชผล ธ.ก.ส. 2026/27" },
    source: "news", sourceLabel: { en: "News report — rules change by season", th: "ข่าว — เงื่อนไขเปลี่ยนตามฤดูกาล" },
    benefit: { en: "Several measures announced in the news; rules and rounds change by season.", th: "มีหลายมาตรการในข่าว เงื่อนไขและรอบเปลี่ยนตามฤดูกาล" },
    who: { en: "Farmers growing the crops covered in the current round.", th: "เกษตรกรที่ปลูกพืชตามประกาศในรอบนั้น" },
    deadline: null,
    note: { en: "Confirm the current measure, crop list and papers with your BAAC branch before buying or applying.", th: "ตรวจสอบมาตรการ พืชที่เข้าร่วม และเอกสารกับสาขา ธ.ก.ส. ก่อนซื้อหรือยื่นเรื่อง" },
    link: "https://www.baac.or.th",
    linkLabel: { en: "baac.or.th", th: "baac.or.th" },
    papers: [
      { en: "ID card (original)", th: "บัตรประชาชน (ตัวจริง)" },
      { en: "Farmer registration book", th: "สมุดทะเบียนเกษตรกร" },
      { en: "Crop and area list", th: "รายการพืชและพื้นที่" },
      { en: "Bank passbook", th: "สมุดบัญชีธนาคาร" },
      { en: "Farm summary from Farmeez records", th: "สรุปข้อมูลฟาร์มจาก Farmeez" },
    ],
  },
  {
    id: "gap-organic",
    category: "records",
    title: { en: "GAP / organic records", th: "บันทึก GAP / ออร์แกนิก" },
    source: "official", sourceLabel: { en: "Official agency page (DOA)", th: "หน้าทางการ (กรมวิชาการเกษตร)" },
    benefit: { en: "Inspectors look at water, land, hazardous inputs, harvest and records. Farmeez does not claim certification or compliance.", th: "ผู้ตรวจดูแหล่งน้ำ ที่ดิน สารอันตราย การเก็บเกี่ยว และบันทึก Farmeez ไม่ได้อ้างว่าผ่านการรับรอง" },
    who: { en: "Farms preparing for a GAP or organic inspection.", th: "ฟาร์มที่เตรียมตรวจ GAP หรือออร์แกนิก" },
    deadline: null,
    note: { en: "Compare your records with the current official form at gap.doa.go.th before building a pack.", th: "เทียบบันทึกกับแบบฟอร์มทางการล่าสุดที่ gap.doa.go.th ก่อนจัดชุดเอกสาร" },
    link: "https://gap.doa.go.th",
    linkLabel: { en: "gap.doa.go.th", th: "gap.doa.go.th" },
    papers: [
      { en: "Land, water and input records", th: "บันทึกที่ดิน แหล่งน้ำ และปัจจัยการผลิต" },
      { en: "Hazardous input purchase/use log", th: "บันทึกซื้อ/ใช้สารอันตราย" },
      { en: "Harvest and sales history", th: "ประวัติการเก็บเกี่ยวและขาย" },
      { en: "Farm summary from Farmeez records", th: "สรุปข้อมูลฟาร์มจาก Farmeez" },
    ],
  },
];

const T = {
  en: { title: "Support finder — checked checklist", intro: "A short checked list of Thai farm support programmes, stored offline. Nothing is sent anywhere. Confirm with the office before you apply — rules can change.", disclaimer: "Checked 19 Dec 2026. This is a guide, not an official application and not an approval. Farmeez never applies for you or takes a commission. Ticks stay only on this device.", print: "Print", filterLabel: "Show entries for", progressLabel: "Checklist progress", openTitle: "Open entries", closedTitle: "Closed / expired", footer: "Expired entries leave the open list automatically. Re-check the list every month; official links open only when you tap them.", all: "All farms", farmer: "Farmer / general", solar: "Household solar / energy", records: "Records / GAP / loans", checked: "Checked", deadline: "Deadline", noDeadline: "No fixed date found — check with the office", daysLeft: "days left", closed: "Closed", gotFromFarmeez: "Farmeez can produce this from your records", summary: "Get farm summary PDF" },
  th: { title: "สิทธิ์และทุน — รายการตรวจสอบ", intro: "รายการมาตรการช่วยเหลือเกษตรกรไทยแบบสั้น เก็บไว้ออฟไลน์ ไม่มีการส่งข้อมูลออกไป ตรวจสอบกับเจ้าหน้าที่ก่อนยื่นเรื่อง เพราะเงื่อนไขอาจเปลี่ยน", disclaimer: "ตรวจสอบล่าสุด 19 ธ.ค. 2026 นี่เป็นแนวทาง ไม่ใช่แบบฟอร์มราชการและไม่ใช่การรับรองผล Farmeez ไม่ยื่นเรื่องแทนและไม่คิดค่าคอมมิชชัน เครื่องหมายถูกเก็บไว้ในเครื่องนี้เท่านั้น", print: "พิมพ์", filterLabel: "แสดงสำหรับ", progressLabel: "ความคืบหน้ารายการ", openTitle: "รายการที่ยังเปิด", closedTitle: "ปิดแล้ว / หมดเขต", footer: "รายการหมดเขตจะออกจากรายการเปิดโดยอัตโนมัติ ตรวจรายการทุกเดือน ลิงก์ทางการจะเปิดเมื่อกดเท่านั้น", all: "ทุกฟาร์ม", farmer: "เกษตรกรทั่วไป", solar: "โซลาร์บ้าน/พลังงาน", records: "บันทึก/GAP/สินเชื่อ", checked: "ตรวจเมื่อ", deadline: "กำหนดปิด", noDeadline: "ไม่พบวันตายตัว — สอบถามหน่วยงาน", daysLeft: "วันคงเหลือ", closed: "ปิดแล้ว", gotFromFarmeez: "Farmeez สร้างเอกสารนี้จากบันทึกของคุณได้", summary: "ดาวน์โหลดสรุปฟาร์ม PDF" },
};
let lang = localStorage.getItem("farmeez.support.lang") || "th";
let filter = "all";
const ticks = JSON.parse(localStorage.getItem("farmeez.support.ticks") || "{}");

function saveTicks() { localStorage.setItem("farmeez.support.ticks", JSON.stringify(ticks)); }
function daysBetween(a, b) { return Math.round((new Date(b + "T00:00:00") - new Date(a + "T00:00:00")) / 86400000); }
function el(tag, attrs, text) { const n = document.createElement(tag); if (attrs) for (const [k,v] of Object.entries(attrs)) { if (k === "class") n.className = v; else n.setAttribute(k, v); } if (text != null) n.textContent = text; return n; }

function renderEntry(e) {
  const t = T[lang];
  const card = el("article", { class: "card" });
  card.appendChild(el("h3", null, e.title[lang]));
  const tags = el("div");
  const official = e.source === "official" || e.source === "agency";
  tags.appendChild(el("span", { class: "tag" }, e.sourceLabel[lang]));
  tags.appendChild(el("span", { class: "tag" }, `${t.checked}: ${CHECKED_ON}`));
  if (e.deadline) {
    const left = daysBetween(todayIso, e.deadline);
    tags.appendChild(el("span", { class: "tag " + (left <= 45 ? "warn" : "") }, `${t.deadline}: ${e.deadline} (${left} ${t.daysLeft})`));
  } else {
    tags.appendChild(el("span", { class: "tag warn" }, t.noDeadline));
  }
  card.appendChild(tags);
  card.appendChild(el("p", null, e.benefit[lang]));
  card.appendChild(el("p", { class: "small muted" }, `${lang === "th" ? "สำหรับ" : "Who"}: ${e.who[lang]}`));
  card.appendChild(el("p", { class: "small" }, e.note[lang]));
  if (e.link) {
    const p = el("p", { class: "small" });
    const a = el("a", { href: e.link, target: "_blank", rel: "noopener noreferrer" }, e.linkLabel[lang]);
    p.appendChild(a);
    card.appendChild(p);
  }
  card.appendChild(el("p", { class: "small" }, e.linkLabel[lang] && !e.link ? e.linkLabel[lang] : ""));
  const list = el("div", { class: "small" });
  e.papers.forEach((paper, idx) => {
    const key = e.id + ":" + idx;
    const lab = el("label", { class: "check" });
    const cb = el("input", { type: "checkbox" });
    cb.checked = !!ticks[key];
    cb.addEventListener("change", () => { ticks[key] = cb.checked; saveTicks(); render(); });
    lab.appendChild(cb);
    lab.appendChild(el("span", null, paper[lang] + (paper.en === "Farm summary from Farmeez records" || paper.en === "Farm records summary (income, expense, harvest, sales)" || paper.en === "Farm summary is not required; keep household documents ready" || paper.en === "Harvest and sales history" ? "" : "")));
    list.appendChild(lab);
  });
  card.appendChild(list);
  if (e.papers.some(p => p.en.includes("Farmeez"))) {
    const b = el("button", { type: "button", class: "primary small" }, t.summary);
    b.addEventListener("click", async () => {
      const token = localStorage.getItem("farmeez.token");
      if (!token) { alert(lang === "th" ? "เข้าสู่ระบบ Hub ก่อนเพื่อสร้างสรุปฟาร์ม" : "Sign in to the Hub first to generate the farm summary."); return; }
      try {
        const res = await fetch("/api/farm-summary.pdf?lang=" + lang, { headers: { Authorization: "Bearer " + token } });
        if (!res.ok) throw new Error(String(res.status));
        const url = URL.createObjectURL(await res.blob());
        window.open(url, "_blank", "noopener");
      } catch (x) {
        alert(lang === "th" ? "สร้างสรุปฟาร์มไม่สำเร็จ: " + x.message : "Could not build the farm summary: " + x.message);
      }
    });
    card.appendChild(el("p", { class: "noprint" })).appendChild(b);
  }
  return card;
}

function render() {
  const t = T[lang];
  document.documentElement.lang = lang;
  document.getElementById("title").textContent = t.title;
  document.getElementById("intro").textContent = t.intro;
  document.getElementById("disclaimer").textContent = t.disclaimer;
  document.getElementById("filterLabel").textContent = t.filterLabel;
  document.getElementById("progressLabel").textContent = t.progressLabel;
  document.getElementById("openTitle").textContent = t.openTitle;
  document.getElementById("closedTitle").textContent = t.closedTitle;
  document.getElementById("footer").textContent = t.footer;
  document.getElementById("printBtn").textContent = t.print;
  const sel = document.getElementById("filter");
  const opts = { all: t.all, farmer: t.farmer, solar: t.solar, records: t.records };
  for (const [k, v] of Object.entries(opts)) document.getElementById("opt" + k.charAt(0).toUpperCase() + k.slice(1)).textContent = v;
  sel.value = filter;
  const open = [], closed = [];
  for (const e of ENTRIES) {
    if (filter !== "all" && e.category !== filter) continue;
    if (e.deadline && e.deadline < todayIso) closed.push(e); else open.push(e);
  }
  open.sort((a, b) => (a.deadline || "9999") .localeCompare(b.deadline || "9999"));
  const openBox = document.getElementById("entries"); openBox.innerHTML = "";
  open.forEach(e => openBox.appendChild(renderEntry(e)));
  const closedBox = document.getElementById("closed"); closedBox.innerHTML = "";
  closed.forEach(e => closedBox.appendChild(renderEntry(e)));
  document.getElementById("closedWrap").classList.toggle("hidden", closed.length === 0);
  const total = ENTRIES.reduce((n, e) => n + e.papers.length, 0);
  const done = ENTRIES.reduce((n, e) => n + e.papers.filter((_, i) => ticks[e.id + ":" + i]).length, 0);
  document.getElementById("progress").textContent = `${done} / ${total}`;
}
document.getElementById("langBtn").addEventListener("click", () => { lang = lang === "th" ? "en" : "th"; localStorage.setItem("farmeez.support.lang", lang); render(); });
document.getElementById("filter").addEventListener("change", (ev) => { filter = ev.target.value; render(); });
document.getElementById("printBtn").addEventListener("click", () => window.print());
render();
