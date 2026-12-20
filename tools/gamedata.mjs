// Rigenera names.json, upgrades.json, leagues.json e api_names.json in app/src/main/assets dai dati di gioco di ClashKingInc/clashy.py (MIT).
// Uso, dalla radice del progetto: node tools/gamedata.mjs   (richiede gh autenticato)
import { execFileSync } from 'node:child_process';
import { mkdirSync, writeFileSync } from 'node:fs';
const gh = (...a) => execFileSync('gh', ['api', ...a], { encoding: 'utf8', maxBuffer: 3e8 });
const repo = 'repos/ClashKingInc/clashy.py';
const [sha, date] = gh(`${repo}/commits?path=coc/static/static_data.json&per_page=1`, '--jq', '.[0]|.sha,.commit.author.date').trim().split('\n');
const raw = (f) => JSON.parse(gh(`${repo}/contents/coc/static/${f}?ref=${sha}`, '-H', 'Accept: application/vnd.github.raw'));
const data = raw('static_data.json');
const text = raw('translations.json');

const names = {}, upgrades = {};
for (const kind of ['buildings', 'traps', 'troops', 'guardians', 'spells', 'heroes', 'pets', 'equipment', 'helpers']) {
  // Edifici e trappole: la riga N contiene il costo per ARRIVARE a N. Tutto il resto: il costo per passare da N a N+1.
  const reaches = kind === 'buildings' || kind === 'traps';
  for (const o of data[kind]) {
    names[o._id] = text[o.TID?.name]?.IT || o.name;
    const steps = {};
    for (const row of o.levels ?? []) {
      const from = reaches ? row : o.levels.find((r) => r.level === row.level - 1);
      if (!from) continue;
      const need = Object.entries(row).find(([k]) => /^required_(lab|pet_house|hero_tavern|blacksmith)_level$/.test(k))?.[1];
      steps[row.level] = {
        cost: from.build_cost ?? from.upgrade_cost, seconds: from.build_time ?? from.upgrade_time ?? 0,
        townHall: row.required_townhall, ...(need ? { building: need } : {}),
      };
    }
    if (Object.keys(steps).length) upgrades[o._id] = { kind, village: o.village ?? 'home', resource: o.upgrade_resource, ...(kind === 'equipment' ? { hero: data.heroes.find((h) => h.name === o.hero)?._id } : {}), steps };
  }
}
// L'API indica truppe, eroi, incantesimi ed equipaggiamenti del villaggio principale solo con il nome inglese.
// Un nome può avere più identificatori (versioni temporanee): l'app sceglie quello posseduto.
const api = {};
for (const kind of ['troops', 'spells', 'heroes', 'pets', 'equipment'])
  for (const o of data[kind]) if ((o.village ?? 'home') === 'home') (api[o.name] ??= []).push(o._id);

// Leghe classificate: l'API dà solo il nome inglese e non quanti attacchi spettano ogni settimana.
// Leggende I ha regole proprie (8 sembra giornaliero): 0 significa totale settimanale non noto.
const leagues = {};
for (const l of data.league_tiers) leagues[l._id] = { name: text[l.TID?.name]?.IT || l.name, attacks: l._id === 105000036 ? 0 : l.battle_count ?? 0,
  ...(l.promote_percentage != null && l.demote_percentage != null ? { promote: l.promote_percentage, demote: l.demote_percentage } : {}) };

// Controllo su un valore noto da due fonti indipendenti: se fallisce è cambiato il formato o il bilanciamento.
const check = upgrades[1000106]?.steps[11];
if (check?.cost !== 26000000 || check.seconds !== 1166400) console.warn('ATTENZIONE: Caserma delle squadre 11 diversa dal valore atteso', check);

mkdirSync('app/src/main/assets', { recursive: true });
writeFileSync('app/src/main/assets/names.json', JSON.stringify(names, null, 1) + '\n');
writeFileSync('app/src/main/assets/upgrades.json', JSON.stringify({ source: sha, date, items: upgrades }) + '\n');
writeFileSync('app/src/main/assets/api_names.json', JSON.stringify(api, null, 1) + '\n');
writeFileSync('app/src/main/assets/leagues.json', JSON.stringify(leagues, null, 1) + '\n');
console.log(`${Object.keys(names).length} nomi, ${Object.keys(upgrades).length} voci con miglioramenti, dati del ${date} (${sha.slice(0, 7)})`);
