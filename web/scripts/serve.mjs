#!/usr/bin/env node
/**
 * Zero-dependency static HTTP server for testing Attie's Coloring Book locally
 * or over local Wi-Fi on an iPad.
 *
 * Usage:
 *   node web/scripts/serve.mjs [--port 8080] [--host 127.0.0.1]
 */

import http from "node:http";
import fs from "node:fs";
import path from "node:path";
import os from "node:os";
import { fileURLToPath } from "node:url";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const webDir = path.resolve(__dirname, "..");

const MIME_TYPES = {
  ".html": "text/html; charset=utf-8",
  ".js": "text/javascript; charset=utf-8",
  ".mjs": "text/javascript; charset=utf-8",
  ".css": "text/css; charset=utf-8",
  ".json": "application/json; charset=utf-8",
  ".webmanifest": "application/manifest+json; charset=utf-8",
  ".png": "image/png",
  ".svg": "image/svg+xml",
  ".webp": "image/webp",
  ".ico": "image/x-icon",
};

export function createStaticServer(rootDir = webDir) {
  return http.createServer((req, res) => {
    const reqUrl = new URL(req.url || "/", "http://localhost");
    let pathname = decodeURIComponent(reqUrl.pathname);
    if (pathname === "/") {
      pathname = "/index.html";
    }

    const resolved = path.resolve(rootDir, "." + pathname);
    if (!resolved.startsWith(rootDir + path.sep) && resolved !== rootDir) {
      res.writeHead(403, { "Content-Type": "text/plain" });
      res.end("Forbidden");
      return;
    }

    fs.stat(resolved, (statErr, stats) => {
      if (statErr || !stats.isFile()) {
        res.writeHead(404, { "Content-Type": "text/plain" });
        res.end("Not Found");
        return;
      }

      const ext = path.extname(resolved).toLowerCase();
      const contentType = MIME_TYPES[ext] || "application/octet-stream";
      const headers = {
        "Content-Type": contentType,
        "Cache-Control": "no-store, no-cache, must-revalidate",
        Pragma: "no-cache",
      };
      if (pathname === "/sw.js") {
        headers["Service-Worker-Allowed"] = "/";
      }

      res.writeHead(200, headers);
      fs.createReadStream(resolved).pipe(res);
    });
  });
}

function getLocalLanIps() {
  const ips = [];
  const nets = os.networkInterfaces();
  for (const list of Object.values(nets)) {
    for (const iface of list || []) {
      if (iface.family === "IPv4" && !iface.internal) {
        ips.push(iface.address);
      }
    }
  }
  return ips;
}

const isMain = process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url);

if (isMain) {
  const args = process.argv.slice(2);
  let port = 8080;
  let host = "0.0.0.0";
  for (let i = 0; i < args.length; i += 1) {
    if (args[i] === "--port" && args[i + 1]) {
      port = Number(args[i + 1]);
      i += 1;
    } else if (args[i] === "--host" && args[i + 1]) {
      host = args[i + 1];
      i += 1;
    }
  }

  const server = createStaticServer(webDir);
  server.listen(port, host, () => {
    console.log(`Attie's Coloring Book running at:`);
    console.log(`  Local: http://localhost:${port}`);
    if (host === "0.0.0.0") {
      for (const ip of getLocalLanIps()) {
        console.log(`  Wi-Fi (iPad): http://${ip}:${port}`);
      }
    }
  });
}
