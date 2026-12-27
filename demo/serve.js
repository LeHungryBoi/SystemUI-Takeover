// 零依赖本地静态服务器：node demo/serve.js 后访问 http://127.0.0.1:8765/demo/
const http = require("http");
const fs = require("fs");
const path = require("path");

const root = path.resolve(__dirname, "..");
const port = Number(process.env.PORT) || 8765;
const types = {
    ".html": "text/html; charset=utf-8",
    ".js": "text/javascript; charset=utf-8",
    ".css": "text/css; charset=utf-8",
    ".json": "application/json; charset=utf-8",
    ".svg": "image/svg+xml",
    ".png": "image/png",
};

http.createServer((req, res) => {
    try {
        const urlPath = decodeURIComponent((req.url || "/demo/").split("?")[0]);
        let fp = path.normalize(path.join(root, urlPath));
        if (!fp.startsWith(root)) { res.writeHead(403); res.end(); return; }
        if (fs.existsSync(fp) && fs.statSync(fp).isDirectory()) fp = path.join(fp, "index.html");
        if (!fs.existsSync(fp)) { res.writeHead(404); res.end("not found"); return; }
        res.writeHead(200, { "Content-Type": types[path.extname(fp).toLowerCase()] || "application/octet-stream" });
        fs.createReadStream(fp).pipe(res);
    } catch (err) {
        res.writeHead(500);
        res.end(String(err));
    }
}).listen(port, "127.0.0.1", () => {
    console.log(`Takeover demo server: http://127.0.0.1:${port}/demo/`);
});
