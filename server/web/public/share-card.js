// Local-only share card generator: no network, no upload, explicit download/print only.
const cv = document.getElementById("cv");
const ctx = cv.getContext("2d");
const ids = ["farm","product","price","unit","qty","phone","place","note"];
function draw() {
  const v = Object.fromEntries(ids.map(id => [id, document.getElementById(id).value.trim()]));
  const W = cv.width, H = cv.height;
  const g = ctx.createLinearGradient(0, 0, W, H);
  g.addColorStop(0, "#07170a"); g.addColorStop(1, "#173a22");
  ctx.fillStyle = g; ctx.fillRect(0, 0, W, H);
  ctx.fillStyle = "#a5d046"; ctx.fillRect(0, 0, W, 26);
  ctx.fillStyle = "#f4f0e3"; ctx.textBaseline = "top";
  ctx.font = "700 54px system-ui, 'Noto Sans Thai', sans-serif";
  ctx.fillText(v.farm || "Farmeez", 64, 76, W - 128);
  ctx.font = "700 86px system-ui, 'Noto Sans Thai', sans-serif";
  ctx.fillStyle = "#ffffff";
  ctx.fillText(v.product || "Product", 64, 200, W - 128);
  ctx.fillStyle = "#a5d046";
  ctx.font = "800 120px system-ui, sans-serif";
  const price = Number(v.price);
  const priceText = "฿" + (Number.isFinite(price) ? price.toLocaleString("en-US", { maximumFractionDigits: 2 }) : "0");
  ctx.fillText(priceText, 64, 330, W - 128);
  ctx.fillStyle = "#f4f0e3";
  ctx.font = "600 48px system-ui, 'Noto Sans Thai', sans-serif";
  ctx.fillText((v.unit ? "/ " + v.unit : ""), 64, 480, W - 128);
  ctx.font = "500 46px system-ui, 'Noto Sans Thai', sans-serif";
  if (v.qty) ctx.fillText("Available: " + v.qty + (v.unit ? " " + v.unit : ""), 64, 580, W - 128);
  let y = 680;
  ctx.font = "600 46px system-ui, 'Noto Sans Thai', sans-serif";
  ctx.fillText("📞 " + (v.phone || ""), 64, y, W - 128); y += 70;
  if (v.place) { ctx.fillText("📍 " + v.place, 64, y, W - 128); y += 70; }
  ctx.font = "400 40px system-ui, 'Noto Sans Thai', sans-serif";
  ctx.fillStyle = "#d7e6d3";
  wrap(v.note, 64, y, W - 128, 56, 2);
  ctx.fillStyle = "#a5d046"; ctx.font = "600 32px system-ui, sans-serif";
  ctx.fillText("Made locally with Farmeez — not posted anywhere", 64, H - 70, W - 128);
}
function wrap(text, x, y, maxW, lineH, maxLines) {
  if (!text) return;
  const words = text.split(/\s+/);
  let line = "", lines = 0;
  for (const w of words) {
    const test = line ? line + " " + w : w;
    if (ctx.measureText(test).width > maxW && line) {
      ctx.fillText(line, x, y); y += lineH; line = w; lines++;
      if (lines >= maxLines) return;
    } else line = test;
  }
  if (line && lines < maxLines) ctx.fillText(line, x, y);
}
ids.forEach(id => document.getElementById(id).addEventListener("input", draw));
document.getElementById("langBtn").addEventListener("click", () => {
  const th = document.documentElement.lang !== "th";
  document.documentElement.lang = th ? "th" : "en";
  const L = th ? ["ชื่อฟาร์ม","สินค้า/ผลผลิต","ราคา (บาท)","ต่อหน่วย","จำนวนที่มี (ไม่บังคับ)","โทร / LINE","หมู่บ้าน/อำเภอ/จังหวัด (ไม่บังคับ)","ข้อความสั้น (ไม่บังคับ)"] : ["Farm name","Product / produce","Price (THB)","Per unit","Available quantity (optional)","Phone / LINE","Village / district / province (optional)","Short note (optional)"];
  ids.forEach((id, i) => { document.querySelector(`label[for="${id}"]`).textContent = L[i]; });
  document.querySelector("h1").textContent = th ? "การ์ดประกาศขาย — สร้างในเครื่อง" : "Share card — made on this device";
  document.querySelector(".muted.small").textContent = th ? "สร้างภาพสำหรับ LINE หรือ Facebook ด้วยตัวเอง ไม่มีการโพสต์หรืออัปโหลด และไม่กระทบสต็อกหรือบัญชีเงิน" : "Make a picture for LINE or Facebook yourself. Nothing is posted or uploaded; your stock and cash records are not changed.";
  document.getElementById("downloadBtn").textContent = th ? "ดาวน์โหลด PNG" : "Download PNG";
  document.getElementById("printBtn").textContent = th ? "พิมพ์ / บันทึก PDF" : "Print / Save PDF";
  document.getElementById("hint").textContent = th ? "ข้อมูลไม่ออกจากเครื่องนี้ บันทึกภาพแล้วนำไปแชร์เองตามที่ต้องการ" : "Nothing leaves this device. Share the saved image yourself where you choose.";
});
document.getElementById("downloadBtn").addEventListener("click", () => {
  const a = document.createElement("a");
  a.download = "farmeez-share-card.png";
  a.href = cv.toDataURL("image/png");
  a.click();
});
document.getElementById("printBtn").addEventListener("click", () => {
  const w = window.open("", "_blank");
  if (!w) return;
  w.document.write('<img src="' + cv.toDataURL("image/png") + '" style="max-width:100%">');
  w.document.close(); w.focus(); w.print();
});
draw();
