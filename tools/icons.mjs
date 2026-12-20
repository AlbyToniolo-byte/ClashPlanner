// Scarica in app/src/main/assets/icons le immagini di gioco da ClashKingInc/ClashKingAssets, una per identificatore o livello.
// Uso, dalla radice del progetto: node tools/icons.mjs   (richiede gh autenticato, dopo gamedata.mjs)
// Le immagini sono di Supercell e la sua Fan Content Policy vieta di modificarle: si copiano come sono.
import { execFileSync } from 'node:child_process';
import { mkdirSync, rmSync, writeFileSync } from 'node:fs';
const gh = (...a) => execFileSync('gh', ['api', ...a], { encoding: 'utf8', maxBuffer: 3e8 });
const assets = 'ClashKingInc/ClashKingAssets';
const sha = gh(`repos/${assets}/commits/HEAD`, '--jq', '.sha').trim();
const paths = JSON.parse(gh(`repos/${assets}/git/trees/${sha}?recursive=1`)).tree.map((f) => f.path);
const data = JSON.parse(gh('repos/ClashKingInc/clashy.py/contents/coc/static/static_data.json', '-H', 'Accept: application/vnd.github.raw'));
const clean = (s) => s.toLowerCase().replaceAll(' ', '_').replace(/[.?’]|\\q/g, '');
const level = (p) => Number(p.match(/level_(\d+)/)?.[1] ?? 0);

// ClashKingAssets ha solo il vecchio stemma viola delle Leggende: quello attuale, uguale per tutte e tre, è l'iconUrls di /leaguetiers.
const LEGEND = 'https://api-assets.clashofclans.com/leaguetiers/326/BvEu_UE53UzADvTRiU9AdyOrlvb1RqvBmMau_uX6xm0.png';
const wanted = {};
for (const kind of ['buildings', 'traps', 'troops', 'spells', 'heroes', 'pets', 'equipment', 'guardians', 'helpers', 'league_tiers']) {
  for (const o of data[kind]) {
    const name = clean(o.name);
    const folder = kind === 'league_tiers' ? 'leagues/league-tier'
      : kind === 'buildings' || kind === 'traps' ? `${kind}/${(o.village ?? 'home') === 'home' ? 'home-village' : 'builder-base'}` : kind;
    const base = `assets/${folder}/${name}`;
    // Edifici e trappole cambiano aspetto: un'immagine per livello, "id-livello".
    const levels = paths.filter((p) => p.startsWith(`${base}/level_`));
    for (const p of levels) wanted[`${o._id}-${level(p)}`] = p;
    if (levels.length) continue;
    const found = [`${base}/icon.webp`, `${base}.webp`, `${base}.png`].find((p) => paths.includes(p));
    const legend = o._id >= 105000034 && o._id <= 105000036 ? LEGEND : undefined;
    if (found ?? legend) wanted[o._id] = found ?? legend; else console.warn('senza icona:', o._id, o.name);
  }
}
// Equipaggiamenti non ancora in ClashKingAssets.
const extra = {
  90000063: 'https://raw.githubusercontent.com/NinjaInShade/clash-armies/HEAD/src/lib/assets/heroes/equipment/Blizzard%20Axe.webp',
};
for (const [id, url] of Object.entries(extra)) wanted[id] ??= url;
for (const ore of ['shiny_ore', 'glowy_ore', 'starry_ore']) wanted[ore] = `assets/resources/${ore}.webp`;
const out = 'app/src/main/assets/icons';
rmSync(out, { recursive: true, force: true });
mkdirSync(out, { recursive: true });
const queue = Object.entries(wanted);
let bytes = 0;
await Promise.all(Array.from({ length: 16 }, async () => {
  for (let next; (next = queue.pop());) {
    const [id, path] = next;
    const reply = await fetch(path.startsWith('https:') ? path : `https://raw.githubusercontent.com/${assets}/${sha}/${path.split('/').map(encodeURIComponent).join('/')}`);
    if (!reply.ok) throw new Error(`${reply.status} ${path}`);
    const body = Buffer.from(await reply.arrayBuffer());
    bytes += body.length;
    writeFileSync(`${out}/${id}`, body); // senza estensione: il formato si riconosce dal contenuto
  }
}));
console.log(`${Object.keys(wanted).length} icone, ${(bytes / 1e6).toFixed(1)} MB (${sha.slice(0, 7)})`);
