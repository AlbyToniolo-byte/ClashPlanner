// Rigenera names.json, upgrades.json, leagues.json, api_names.json, zapquake.json e base.json in app/src/main/assets dai dati di gioco di ClashKingInc/clashy.py (MIT).
// Uso, dalla radice del progetto: node tools/gamedata.mjs   (richiede gh autenticato)
import { execFileSync } from 'node:child_process';
import { mkdirSync, writeFileSync } from 'node:fs';
const gh = (...a) => execFileSync('gh', ['api', ...a], { encoding: 'utf8', maxBuffer: 3e8 });
const repo = 'repos/ClashKingInc/clashy.py';
const [sha, date] = gh(`${repo}/commits?path=coc/static/static_data.json&per_page=1`, '--jq', '.[0]|.sha,.commit.author.date').trim().split('\n');
const raw = (f) => JSON.parse(gh(`${repo}/contents/coc/static/${f}?ref=${sha}`, '-H', 'Accept: application/vnd.github.raw'));
const data = raw('static_data.json');
const text = raw('translations.json');

// Solo equipaggiamenti già annunciati: le regole di Supercell vietano di diffondere gli altri.
// Usciti dopo l'ultimo aggiornamento dei dati, dai file del gioco 19.32. Si ignorano appena la fonte li contiene.
// Gli epici nuovi e i leggendari costano meno minerali raffinati e stellari di quelli vecchi.
const shiny = [120, 240, 400, 600, 840, 1120, 1440, ...Array.from({ length: 25 }, (_, i) => 1800 + i * 100)];
const rare = { 3: [20, 0], 6: [50, 0], 9: [100, 10], 12: [250, 15], 15: [450, 30], 18: [600, 50], 21: [650, 90], 24: [700, 110], 27: [730, 125], 30: [760, 135], 33: [790, 140] };
// Ultimo livello consentito da ogni coppia fabbro e municipio.
const gates = { Legendary: [[15, 1, 8], [18, 3, 10], [21, 5, 12], [24, 7, 14], [27, 8, 15], [30, 9, 16], [33, 11, 18]] };
for (const [_id, name, hero, rarity, IT] of [
  [90000063, 'Blizzard Axe', 'Barbarian King', 'Legendary', 'Ascia delle tormente'],
]) {
  if (data.equipment.some((e) => e._id === _id)) { console.warn(`${name}: ora è nella fonte, togliere l'aggiunta a mano`); continue; }
  const levels = [];
  for (let level = 1; level <= gates[rarity].at(-1)[0]; level++) {
    const [, required_blacksmith_level, required_townhall] = gates[rarity].find(([top]) => level <= top);
    const [glowy_ore, starry_ore] = rare[level + 1] ?? [0, 0];
    levels.push({ level, required_blacksmith_level, required_townhall, upgrade_cost: { shiny_ore: shiny[level - 1], glowy_ore, starry_ore } });
  }
  data.equipment.push({ _id, name, hero, rarity, levels, TID: { name: `extra_${_id}` } });
  if (IT) text[`extra_${_id}`] = { IT };
}

// Il livello 11 del fabbro è dell'8/12/2026, dopo i dati. Costo e durata dai file del gioco 19.32, uguali a quelli della wiki.
const smithy = data.buildings.find((b) => b._id === 1000070).levels;
if (smithy.some((l) => l.level === 11)) console.warn('Fabbro 11: ora è nella fonte, togliere l\'aggiunta a mano');
else smithy.push({ ...smithy.at(-1), level: 11, build_cost: 31000000, build_time: 1339200, required_townhall: 18 });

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
    // Super truppe e squadre combattono al livello delle truppe di base.
    const bases = o.super_troop ? [o.super_troop.original_id] : o.squad?.members.map((m) => m.troop_id);
    if (Object.keys(steps).length) upgrades[o._id] = { kind, village: o.village ?? 'home', resource: o.upgrade_resource, ...(kind === 'equipment' ? { hero: data.heroes.find((h) => h.name === o.hero)?._id } : {}), ...(bases ? { bases } : {}), steps };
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

// Totale pubblicato da Supercell per portare al massimo il primo equipaggiamento leggendario.
const axe = Object.values(upgrades[90000063].steps).reduce((t, { cost }) => [t[0] + cost.shiny_ore, t[1] + cost.glowy_ore, t[2] + cost.starry_ore], [0, 0, 0]);
if (axe.join() !== '79760,5100,705') console.warn('ATTENZIONE: totale dell\'Ascia delle tormente diverso da quello ufficiale', axe);

// ZapQuake: punti vita delle difese e danno di Fulmine, Terremoto ed equipaggiamenti. Le Officine artigianali restano fuori: i loro punti vita dipendono dai moduli.
// La capanna del costruttore non è classificata come difesa, ma dal livello 2 spara.
// Il castello del clan non spara, ma abbatterlo subito tiene dentro le truppe donate. Il Fulmine non lo danneggia, il Terremoto sì: vedi THIRD_PARTY.md.
const HUT = 1000015, CRAFTED = 1000097, CASTLE = 1000014;
// La Torre pirotecnica arriva con il municipio 19 (wiki), che la fonte non indica.
const UNKNOWN_TOWN_HALL = { 1000108: 19 };
// Per arrivare a certi municipi una difesa va fusa con il municipio stesso, e da lì in poi non esiste più.
const merged = Object.fromEntries(data.buildings.find((b) => b._id === 1000001).levels.flatMap((l) => (l.merge_requirement ?? []).map((m) => [m._id, l.level])));
const defenses = {};
for (const b of data.buildings) {
  if (b.village !== 'home' || b._id === CRAFTED || (b.type !== 'Defense' && b._id !== HUT && b._id !== CASTLE)) continue;
  const charge = b.levels.at(-1).supercharge;
  let extra = 0;
  defenses[b._id] = {
    levels: b.levels.map((l) => [l.hitpoints, l.required_townhall ?? UNKNOWN_TOWN_HALL[b._id]]),
    ...(b._id === CASTLE ? { lightningProof: true } : {}),
    ...(merged[b._id] ? { until: merged[b._id] - 1 } : {}),
    // Ogni carica aggiunge il proprio bonus a quelle precedenti.
    ...(charge ? { charges: { townHall: charge.required_townhall, extra: charge.levels.map((l) => (extra += l.hitpoints_buff)) } } : {}),
  };
}
const spell = (id) => data.spells.find((x) => x._id === id);
const lightning = spell(26000000), quake = spell(26000010);
// La fonte riporta danno 0 per il Terremoto: millesimi dei punti vita massimi dalla wiki, vedi THIRD_PARTY.md.
const QUAKE = [145, 170, 210, 250, 290, 290, 290, 290];
if (quake.levels.some((l) => l.damage) || quake.levels.length !== QUAKE.length) console.warn('ATTENZIONE: i dati del Terremoto sono cambiati nella fonte, ricontrollare QUAKE');
// La fonte non riporta il danno delle abilità: valori da ClashCalc (MIT), vedi THIRD_PARTY.md. La Freccia gigante vale doppio sulla Difesa aerea.
const every3 = (first, ...rest) => [first, first, ...rest.flatMap((d) => [d, d, d])];
const GEAR = {
  90000017: { damage: [...every3(750, 850, 1000, 1100, 1200, 1350), 1500], airDefense: 2 },
  90000053: { damage: [...every3(575, 750, 950, 1125, 1325, 1500, 1700, 1875, 2050), 2150] },
  90000022: { damage: [1500, 1500, 1700, 1700, 1800, 1950, 1950, 2050, 2200, 2200, 2350, 2650, 2650, 2750, 3100, 3100, 3250, 3400, 3400, 3500, 3650, 3650, 3750, 3900, 3900, 3950, 4100] },
};
for (const [id, { damage }] of Object.entries(GEAR))
  if (data.equipment.find((e) => e._id === +id)?.levels.length !== damage.length) console.warn(`ATTENZIONE: livelli di ${names[id]} cambiati nella fonte, ricontrollare GEAR`);
const zapquake = { lightning: { space: lightning.housing_space, damage: lightning.levels.map((l) => l.damage) }, earthquake: { space: quake.housing_space, permille: QUAKE }, equipment: GEAR, defenses };

// Editor di basi: ingombro, quantità per municipio, raggio e danno. Un raggio di 100 è una casella.
const townHalls = data.buildings.find((b) => b._id === 1000001).levels;
const WALL = 1000010, BANNER = 1000900;
const pieces = {};
for (const o of [...data.buildings, ...data.traps]) {
  if ((o.village ?? 'home') !== 'home' || o._id === 1000001) continue;
  let total = 0;
  const counts = townHalls.map((l) => (total += (l.unlocks ?? []).find((u) => u._id === o._id)?.quantity ?? 0)).map((n, i) => (merged[o._id] && i + 1 >= merged[o._id] ? 0 : n));
  if (!total) { console.warn('senza quantità:', o._id, o.name); continue; }
  const trap = data.traps.includes(o), shot = (l) => l.dps || Math.round((l.damage ?? 0) * 1000 / l.attack_speed) || 0;
  // Ogni riga: municipio, raggio, raggio minimo, danno al secondo, poi gli stessi tre valori della seconda modalità.
  const rows = trap || !o.levels.some((l) => l.attack_range) || o._id === CASTLE ? [] : o.levels.filter((l) => l.attack_range).map((l) => [
    l.required_townhall ?? UNKNOWN_TOWN_HALL[o._id], l.attack_range, l.min_range ?? 0, shot(l), ...(l.alt ? [l.alt.attack_range, l.alt.min_range ?? 0, shot(l.alt)] : [])]);
  const aim = (x) => (x.is_air_targeting ? 1 : 0) + (x.is_ground_targeting ? 2 : 0);
  const uses = {};
  for (const m of o.levels[0].merge_requirement ?? []) uses[m._id] = (uses[m._id] ?? 0) + 1;
  pieces[o._id] = {
    size: o.width, ...(trap ? {} : { hit: o.hitbox_width ?? 1 }),
    group: trap ? 'trap' : o._id === WALL ? 'wall' : o.type === 'Defense' || o._id === HUT ? 'defense' : o.type === 'Resource' ? 'resource' : 'other', counts,
    ...(rows.length ? { rows, aim: o._id === HUT ? 3 : aim(o) || o.levels.reduce((all, l) => all | aim(l), 0) } : {}), ...(rows.length && o.alt ? { alt: aim(o.alt) } : {}),
    ...(trap ? { trigger: o.trigger_radius, aim: (o.air_trigger ? 1 : 0) + (o.ground_trigger ? 2 : 0) } : {}),
    ...(o.cone_angle ? { cone: o.cone_angle, step: o.aim_rotate_step } : {}), ...(Object.keys(uses).length ? { uses } : {}),
  };
}
pieces[1000001] = { size: 4, hit: 3, group: 'other', counts: townHalls.map(() => 1) };
// I vessilli degli eroi non sono nella fonte: quantità e ingombro osservati nell'editor di goofygoblins.gg, identificatore interno all'app.
pieces[BANNER] = { size: 2, hit: 1, group: 'other', counts: [0, 0, 0, 0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 4, 4, 4, 4, 4] };
names[BANNER] = 'Vessillo dell\'eroe';
const reach = [...data.troops, ...data.heroes].filter((t) => (t.village ?? 'home') === 'home' && !t.is_seasonal && !t.squad && t.attack_range >= 100 && t.attack_range < 5000)
  .map((t) => [t._id, t.attack_range, t.is_flying ? 1 : 0]);
const radius = data.spells.filter((s) => !s.is_seasonal && s.levels.at(-1).radius).map((s) => [s._id, Math.round(s.levels.at(-1).radius * 100)]);
// La fonte dà la capanna di B.O.B dal municipio 1 e l'officina artigianale solo dal 19: qui vale quanto mostra goofygoblins.gg.
for (const [id, from] of [[1000064, 6], [1000097, 12]]) pieces[id].counts = townHalls.map((_, i) => (i + 1 >= from ? 1 : 0));
const base = { pieces, reach, radius };

mkdirSync('app/src/main/assets', { recursive: true });
writeFileSync('app/src/main/assets/names.json', JSON.stringify(names, null, 1) + '\n');
writeFileSync('app/src/main/assets/upgrades.json', JSON.stringify({ source: sha, date, items: upgrades }) + '\n');
writeFileSync('app/src/main/assets/api_names.json', JSON.stringify(api, null, 1) + '\n');
writeFileSync('app/src/main/assets/leagues.json', JSON.stringify(leagues, null, 1) + '\n');
writeFileSync('app/src/main/assets/zapquake.json', JSON.stringify({ source: sha, date, ...zapquake }) + '\n');
writeFileSync('app/src/main/assets/base.json', JSON.stringify({ source: sha, date, ...base }) + '\n');
console.log(`${Object.keys(names).length} nomi, ${Object.keys(upgrades).length} voci con miglioramenti, dati del ${date} (${sha.slice(0, 7)})`);
