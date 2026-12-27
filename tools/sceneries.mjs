// Scrive in app/src/main/assets/sceneries.json l'elenco degli scenari di ClashKingInc/ClashKingAssets, fissato a un commit.
// Uso, dalla radice del progetto: node tools/sceneries.mjs   (richiede gh autenticato), poi python tools/sceneries_fit.py per misurarli
// Le miniature, circa 130 kB l'una, non entrano nell'APK: l'app scarica solo quelle che si guardano e le tiene.
import { execFileSync } from 'node:child_process';
import { readFileSync, writeFileSync } from 'node:fs';
const gh = (...a) => execFileSync('gh', ['api', ...a], { encoding: 'utf8', maxBuffer: 3e8 });
const assets = 'ClashKingInc/ClashKingAssets';
const sha = gh(`repos/${assets}/commits/HEAD`, '--jq', '.sha').trim();
const names = JSON.parse(gh(`repos/${assets}/git/trees/${sha}?recursive=1`)).tree.map((f) => f.path.match(/^assets\/sceneries\/([^/]+)\/thumbnail\.webp$/)?.[1]).filter(Boolean).sort();
const file = 'app/src/main/assets/sceneries.json';
const { fits } = JSON.parse(readFileSync(file, 'utf8')); // restano le misure già fatte, finché non si rifanno
writeFileSync(file, JSON.stringify({ sha, names, fits }, null, 1) + '\n');
console.log(`${names.length} scenari (${sha.slice(0, 7)})`);
