// German by default, English for English browsers, like the app. ?lang= in the address wins.
const wanted = new URLSearchParams(location.search).get("lang");
const english = wanted ? wanted === "en" : /^en\b/i.test(navigator.language || "");
if (english) {
  document.documentElement.lang = "en";
  document.title = "Barte: split expenses with friends";
  for (const el of document.querySelectorAll("[data-en]")) el.textContent = el.dataset.en;
  for (const el of document.querySelectorAll("[data-en-src]")) { el.src = el.dataset.enSrc; el.alt = el.dataset.enAlt; }
  for (const el of document.querySelectorAll("[data-en-label]")) el.setAttribute("aria-label", el.dataset.enLabel);
  for (const el of document.querySelectorAll("[data-en-href]")) el.href = el.dataset.enHref;
  const language = document.getElementById("language");
  language.href = "?lang=de";
  language.lang = "de";
  language.textContent = "Deutsch";
}

// The ski trip from the app: every pair owes each other something, four transfers are enough.
const people = ["D", "A", "B", "E", "C"].map((name, i) => {
  const angle = (i * 72 - 90) * Math.PI / 180;
  return { name, x: 200 + 140 * Math.cos(angle), y: 190 + 140 * Math.sin(angle) };
});
const transfers = [["C", "D"], ["E", "A"], ["B", "A"], ["B", "D"]];
const find = (name) => people.find((person) => person.name === name);

document.getElementById("lines").innerHTML = people.flatMap((a, i) => people.slice(i + 1).map((b) =>
  `<line x1="${a.x}" y1="${a.y}" x2="${b.x}" y2="${b.y}"/>`)).join("");
document.getElementById("keep").innerHTML = transfers.map(([from, to]) => {
  const a = find(from), b = find(to), length = Math.hypot(b.x - a.x, b.y - a.y);
  const angle = Math.atan2(b.y - a.y, b.x - a.x) * 180 / Math.PI, end = length - 40;
  return `<path transform="translate(${a.x} ${a.y}) rotate(${angle})" d="M40 0H${end}M${end - 12} -10L${end} 0L${end - 12} 10"/>`;
}).join("");
document.getElementById("people").innerHTML = people.map((person, i) =>
  `<g class="${i ? "" : "me"}"><circle cx="${person.x}" cy="${person.y}" r="27"/><text x="${person.x}" y="${person.y + 7}">${person.name}</text></g>`).join("");

const net = document.getElementById("net");
const button = document.getElementById("netting");
button.addEventListener("click", () => {
  const done = net.classList.toggle("done");
  document.getElementById("count").textContent = english
    ? (done ? "4 transfers and you’re all square" : "10 paybacks")
    : (done ? "Mit 4 Überweisungen seid ihr quitt" : "10 Rückzahlungen");
  button.textContent = english ? (done ? "Start over" : "Net it out") : (done ? "Noch einmal" : "Verrechnen");
});
