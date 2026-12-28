let preferredLanguage = navigator.language;
try { preferredLanguage = localStorage.getItem("lef_language") || preferredLanguage; } catch { /* private browsing */ }
const germanUI = preferredLanguage.startsWith("de");
const uiLocale = germanUI ? "de-DE" : "en-GB";
function tr(value) {
  return germanUI && Object.hasOwn(DE, value) ? DE[value] : value;
}

function statusText(message) {
  if (!germanUI) return message;
  return tr(message)
    .replace(/^(\d+) (?:results|thing\(s\) to do) within (.+?) km of (.*)\.$/, "$1 Ergebnisse im Umkreis von $2 km um $3.")
    .replace(/^Last time you searched near (.*)\. Search again to refresh\.$/, "Letzte Suche bei $1. Zum Aktualisieren erneut suchen.")
    .replace(/^No events within (.+?) km of (.*)\. Try a wider range\.$/, "Keine Veranstaltungen im Umkreis von $1 km um $2. Erweitere den Umkreis.")
    .replace(/^Live scraping .*showing (\d+) <strong>sample<\/strong> event\(s\) near (.*?) so you can.*$/, "$1 <strong>Beispiele</strong> bei $2. Für echte Einträge nutze die Android-App oder die lokale Version.");
}

function initLanguage() {
  const button = document.getElementById("language");
  button.textContent = germanUI ? "English" : "Deutsch";
  button.onclick = () => {
    try { localStorage.setItem("lef_language", germanUI ? "en" : "de"); }
    catch { button.textContent = germanUI ? "Speichern nicht möglich" : "Storage unavailable"; return; }
    location.reload();
  };
  if (!germanUI) return;
  document.documentElement.lang = "de";
  document.title = tr(document.title);
  const banner = document.querySelector(".banner");
  if (banner) banner.textContent = "Hinweis zur Webversion: Manche Portale blockieren den Proxy. Dadurch können Termine und Preise fehlen. Beispieldaten sind gekennzeichnet. Die Android-App und die lokale Version bieten oft mehr Ergebnisse. Die Suche kann ein bis zwei Minuten dauern.";
  const lead = document.querySelector(".lead");
  if (lead) lead.textContent = "Die lokale Version liest die Veranstaltungsseiten direkt und bietet die umfangreichsten Ergebnisse. Sie benötigt Python ab 3.10 und öffnet http://127.0.0.1:5001 im Browser.";
  const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
  while (walker.nextNode()) {
    const node = walker.currentNode;
    if (node.parentElement.closest("script,style,pre,code")) continue;
    const value = node.data.trim().replace(/\s+/g," ");
    const translated = tr(value);
    if (translated !== value) node.data = node.data.replace(node.data.trim(), () => translated);
    else if (node.data.includes("Created by Deltrex")) node.data = node.data.replace("Created by Deltrex", tr("Created by Deltrex"));
  }
  for (const attr of ["aria-label","placeholder","title"]) {
    for (const node of document.querySelectorAll("[" + attr + "]"))
      node.setAttribute(attr, tr(node.getAttribute(attr)));
  }
}
initLanguage();
