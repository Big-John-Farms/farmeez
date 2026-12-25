// Shared EN/TH language toggle for privacy.html and terms.html (CSP: script-src 'self').
(function () {
  const en = document.getElementById("en");
  const th = document.getElementById("th");
  if (!en || !th) return;
  function show(lang) {
    en.hidden = lang !== "en";
    th.hidden = lang !== "th";
    document.documentElement.lang = lang;
  }
  document.getElementById("btnEn").addEventListener("click", () => show("en"));
  document.getElementById("btnTh").addEventListener("click", () => show("th"));
  const saved = localStorage.getItem("farmeez.legal.lang");
  show(saved === "en" ? "en" : "th");
  const termsLink = document.getElementById("termsLink");
  if (termsLink) termsLink.textContent = saved === "en" ? "Terms of use" : "ข้อกำหนดการใช้งาน";
  const privacyLink = document.getElementById("privacyLink");
  if (privacyLink) privacyLink.textContent = saved === "en" ? "Privacy notice" : "ประกาศความเป็นส่วนตัว";
})();
