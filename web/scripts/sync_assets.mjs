#!/usr/bin/env node
/**
 * Syncs Attie's curated coloring pages into web/assets/:
 *  - 7 custom picture-book raster line-art pages (with traced tap-to-fill JSON regions)
 *  - 9 kept original vector drawings from app/src/main/assets/
 */

import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const webDir = path.resolve(__dirname, "..");
const repoRoot = path.resolve(webDir, "..");

const androidAssetsDir = path.join(repoRoot, "app", "src", "main", "assets");
const sourceCatalogPath = path.join(androidAssetsDir, "catalog", "catalog.json");

const destCatalogDir = path.join(webDir, "assets", "catalog");
const destDrawingsDir = path.join(webDir, "assets", "drawings");

fs.mkdirSync(destCatalogDir, { recursive: true });
fs.mkdirSync(destDrawingsDir, { recursive: true });

const CUSTOM_ENTRIES = [
  {
    id: "paddington_bear",
    title: "Paddington Bear",
    category: "Favorites",
    asset: "drawings/paddington_bear.json",
  },
  {
    id: "smiling_collie",
    title: "Smiling Collie",
    category: "Favorites",
    asset: "drawings/smiling_collie.json",
  },
  {
    id: "stuffed_moose",
    title: "Stuffed Moose",
    category: "Favorites",
    asset: "drawings/stuffed_moose.json",
  },
  {
    id: "classic_sailboat",
    title: "Classic Sailboat",
    category: "Favorites",
    asset: "drawings/classic_sailboat.json",
  },
  {
    id: "ferdinand_bull",
    title: "Ferdinand the Bull",
    category: "Favorites",
    asset: "drawings/ferdinand_bull.json",
  },
  {
    id: "trex_father_son",
    title: "Dad & Son T-Rex",
    category: "Dinosaurs",
    asset: "drawings/trex_father_son.json",
  },
  {
    id: "steam_locomotive",
    title: "Steam Locomotive",
    category: "Things That Go",
    asset: "drawings/steam_locomotive.json",
  },
  {
    id: "boeing_737",
    title: "737 Airplane",
    category: "Things That Go",
    asset: "drawings/boeing_737.json",
  },
];

const KEPT_VECTOR_IDS = new Set([
  "happy_fish",
  "gentle_turtle",
  "happy_butterfly",
  "sleepy_owl",
  "moon_rocket",
  "rainbow_cloud",
  "city_bus",
  "rescue_helicopter",
]);

const CUSTOM_IDS = new Set(CUSTOM_ENTRIES.map((e) => e.id));

// Remove any stale synced drawing JSONs in destination first (preserve custom pages)
for (const file of fs.readdirSync(destDrawingsDir)) {
  if (file.endsWith(".json") && !CUSTOM_IDS.has(file.replace(/\.json$/, ""))) {
    fs.unlinkSync(path.join(destDrawingsDir, file));
  }
}

const sourceCatalog = JSON.parse(fs.readFileSync(sourceCatalogPath, "utf8"));
const keptEntries = [];

// Place Attie's custom picture-book pages first in the catalog
for (const custom of CUSTOM_ENTRIES) {
  const customPath = path.join(webDir, "assets", custom.asset);
  if (fs.existsSync(customPath)) {
    keptEntries.push(custom);
  }
}

for (const entry of sourceCatalog.drawings) {
  if (!KEPT_VECTOR_IDS.has(entry.id)) continue;
  const sourceDrawingPath = path.join(androidAssetsDir, entry.asset);
  keptEntries.push(entry);
  const destPath = path.join(webDir, "assets", entry.asset);
  fs.mkdirSync(path.dirname(destPath), { recursive: true });
  fs.copyFileSync(sourceDrawingPath, destPath);
}

const filteredCatalog = {
  schemaVersion: sourceCatalog.schemaVersion,
  drawings: keptEntries,
};

fs.writeFileSync(
  path.join(destCatalogDir, "catalog.json"),
  JSON.stringify(filteredCatalog, null, 2) + "\n",
  "utf8",
);

console.log(
  `Synced ${keptEntries.length} drawings (${keptEntries.filter((e) => CUSTOM_IDS.has(e.id)).length} custom + ${keptEntries.filter((e) => !CUSTOM_IDS.has(e.id)).length} kept vectors).`,
);

if (keptEntries.length !== 16) {
  console.error(`Expected 16 curated drawings, got ${keptEntries.length}`);
  process.exit(1);
}
