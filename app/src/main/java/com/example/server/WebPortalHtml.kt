package com.example.server

object WebPortalHtml {

    fun browserPage(serverName: String, initialPath: String): String {
        val safeName = escapeHtml(serverName)
        val safeInitPath = escapeJsString(initialPath)
        return """
<!DOCTYPE html>
<html lang="es">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>$safeName — Portal Multimedia</title>
<style>
:root{--bg:#000000;--card:#0E0E0E;--elev:#171717;--border:#2E2E2E;--text:#FFFFFF;--muted:#A3A3A3;--inv:#000000;}
*{box-sizing:border-box;}
html,body{margin:0;padding:0;background:var(--bg);color:var(--text);font-family:system-ui,-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif;-webkit-font-smoothing:antialiased;}
button,input,select{font-family:inherit;}
.shell{max-width:1160px;margin:0 auto;padding:16px 18px 48px;}
header{position:sticky;top:0;z-index:20;background:rgba(0,0,0,0.9);backdrop-filter:blur(12px);border-bottom:1px solid var(--border);margin:-16px -18px 18px;padding:14px 18px;}
.hdr-inner{max-width:1124px;margin:0 auto;display:flex;align-items:center;justify-content:space-between;gap:12px;flex-wrap:wrap;}
.brand{display:flex;align-items:center;gap:10px;}
.brand-dot{width:32px;height:32px;border-radius:9px;background:#fff;color:#000;display:grid;place-items:center;font-weight:900;font-size:15px;letter-spacing:-0.5px;}
.brand h1{font-size:18px;margin:0;font-weight:700;letter-spacing:-0.3px;}
.storage-pill{font-family:ui-monospace,SFMono-Regular,Menlo,monospace;font-size:11px;color:var(--muted);background:var(--card);border:1px solid var(--border);padding:5px 10px;border-radius:999px;}
.hdr-actions{display:flex;align-items:center;gap:8px;}
.btn{border:1px solid var(--border);background:var(--card);color:var(--text);border-radius:10px;padding:9px 14px;font-size:13px;font-weight:600;cursor:pointer;display:inline-flex;align-items:center;gap:6px;transition:background .15s,border-color .15s,transform .1s;text-decoration:none;white-space:nowrap;}
.btn:hover{background:var(--elev);border-color:#525252;}
.btn:active{transform:scale(0.98);}
.btn-primary{background:#fff;color:#000;border-color:#fff;}
.btn-primary:hover{background:#E5E5E5;border-color:#E5E5E5;}
.btn-icon{padding:9px 10px;}
.btn-sm{padding:6px 10px;font-size:12px;border-radius:8px;}
.breadcrumbs{display:flex;align-items:center;gap:6px;flex-wrap:wrap;margin-bottom:14px;font-family:ui-monospace,SFMono-Regular,Menlo,monospace;font-size:12px;}
.crumb{background:transparent;border:none;color:var(--muted);cursor:pointer;padding:4px 8px;border-radius:6px;font-family:inherit;font-size:12px;}
.crumb:hover{background:var(--elev);color:#fff;}
.crumb.active{color:#fff;font-weight:700;background:var(--card);border:1px solid var(--border);}
.sep{color:#525252;}
.toolbar{background:var(--card);border:1px solid var(--border);border-radius:14px;padding:12px;margin-bottom:16px;display:flex;flex-direction:column;gap:10px;}
.toolbar-row{display:flex;gap:8px;flex-wrap:wrap;align-items:center;}
.search-wrap{position:relative;flex:1;min-width:180px;}
.search-wrap input{width:100%;background:#000;border:1px solid var(--border);color:#fff;border-radius:10px;padding:9px 12px 9px 34px;font-size:13px;outline:none;}
.search-wrap input:focus{border-color:#fff;}
.search-ico{position:absolute;left:11px;top:50%;transform:translateY(-50%);color:var(--muted);font-size:13px;pointer-events:none;}
select.ctl{background:#000;border:1px solid var(--border);color:#fff;border-radius:10px;padding:8px 10px;font-size:12px;outline:none;cursor:pointer;}
select.ctl:focus{border-color:#fff;}
.pills{display:flex;gap:6px;flex-wrap:wrap;}
.pill{border:1px solid var(--border);background:#000;color:var(--muted);padding:6px 12px;border-radius:999px;font-size:12px;font-weight:600;cursor:pointer;transition:all .15s;}
.pill:hover{color:#fff;border-color:#525252;}
.pill.active{background:#fff;color:#000;border-color:#fff;}
.stats-line{font-size:12px;color:var(--muted);margin-bottom:10px;display:flex;justify-content:space-between;align-items:center;font-family:ui-monospace,SFMono-Regular,Menlo,monospace;}
.grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(220px,1fr));gap:14px;}
.list{display:flex;flex-direction:column;gap:8px;}
.card{background:var(--card);border:1px solid var(--border);border-radius:14px;overflow:hidden;display:flex;flex-direction:column;transition:border-color .15s,background .15s;}
.card:hover{border-color:#737373;background:#121212;}
.thumb{position:relative;aspect-ratio:16/10;background:linear-gradient(135deg,#121212,#1d1d1d);display:grid;place-items:center;cursor:pointer;overflow:hidden;}
.thumb img{width:100%;height:100%;object-fit:cover;display:block;transition:transform .25s ease;}
.card:hover .thumb img{transform:scale(1.03);}
.thumb-glyph{font-size:32px;opacity:.85;}
.badge{position:absolute;bottom:8px;right:8px;background:rgba(0,0,0,0.82);border:1px solid rgba(255,255,255,0.2);color:#fff;font-family:ui-monospace,SFMono-Regular,Menlo,monospace;font-size:10px;font-weight:700;padding:3px 7px;border-radius:6px;}
.badge-tl{position:absolute;top:8px;left:8px;background:#fff;color:#000;font-size:10px;font-weight:800;padding:3px 7px;border-radius:6px;letter-spacing:.3px;}
.card-body{padding:11px 12px;display:flex;flex-direction:column;gap:8px;flex:1;}
.name{font-size:13px;font-weight:600;color:#fff;line-height:1.35;word-break:break-word;display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden;cursor:pointer;}
.meta{font-family:ui-monospace,SFMono-Regular,Menlo,monospace;font-size:11px;color:var(--muted);}
.actions{display:flex;gap:6px;margin-top:auto;padding-top:4px;}
.actions .btn{flex:1;justify-content:center;}
.row{background:var(--card);border:1px solid var(--border);border-radius:12px;padding:10px 12px;display:flex;align-items:center;gap:12px;transition:border-color .15s,background .15s;}
.row:hover{border-color:#737373;background:#121212;}
.row-thumb{width:56px;height:40px;border-radius:8px;background:var(--elev);display:grid;place-items:center;overflow:hidden;flex-shrink:0;cursor:pointer;}
.row-thumb img{width:100%;height:100%;object-fit:cover;}
.row-info{flex:1;min-width:0;cursor:pointer;}
.row-info .name{-webkit-line-clamp:1;}
.row-actions{display:flex;gap:6px;flex-shrink:0;}
.empty{background:var(--card);border:1px dashed var(--border);border-radius:14px;padding:42px 20px;text-align:center;color:var(--muted);}
.empty h3{margin:10px 0 4px;color:#fff;font-size:16px;}
.modal-bg{position:fixed;inset:0;background:rgba(0,0,0,0.82);backdrop-filter:blur(6px);z-index:50;display:none;align-items:center;justify-content:center;padding:18px;}
.modal-bg.open{display:flex;}
.modal{background:var(--card);border:1px solid var(--border);border-radius:18px;width:100%;max-width:460px;padding:22px;box-shadow:0 24px 64px rgba(0,0,0,0.7);}
.modal h2{margin:0 0 8px;font-size:18px;}
.modal p{margin:0 0 18px;font-size:13px;color:var(--muted);line-height:1.5;}
.modal-btns{display:flex;gap:8px;justify-content:flex-end;margin-top:16px;}
.dropzone{border:2px dashed var(--border);border-radius:14px;padding:28px 16px;text-align:center;cursor:pointer;transition:border-color .15s,background .15s;background:#050505;}
.dropzone.drag{border-color:#fff;background:#141414;}
.upload-list{margin-top:14px;display:flex;flex-direction:column;gap:8px;max-height:220px;overflow:auto;}
.up-item{background:#050505;border:1px solid var(--border);border-radius:10px;padding:10px;}
.up-top{display:flex;justify-content:space-between;font-size:12px;gap:8px;margin-bottom:6px;}
.bar{height:5px;background:#262626;border-radius:99px;overflow:hidden;}
.bar > div{height:100%;background:#fff;width:0%;transition:width .12s;}
.lightbox-img{max-width:92vw;max-height:78vh;border-radius:12px;display:block;margin:0 auto;border:1px solid var(--border);}
.toast{position:fixed;bottom:20px;left:50%;transform:translateX(-50%);background:#fff;color:#000;padding:10px 18px;border-radius:999px;font-size:13px;font-weight:700;z-index:80;display:none;box-shadow:0 12px 32px rgba(0,0,0,.5);}
.toast.show{display:block;}
@media (max-width:600px){
  .grid{grid-template-columns:repeat(2,1fr);gap:10px;}
  .row{flex-wrap:wrap;}
  .row-actions{width:100%;justify-content:flex-end;}
  .storage-pill{display:none;}
}
</style>
</head>
<body>
<header>
  <div class="hdr-inner">
    <div class="brand">
      <div class="brand-dot">NL</div>
      <div>
        <h1>$safeName</h1>
      </div>
      <span id="storagePill" class="storage-pill">Bóveda…</span>
    </div>
    <div class="hdr-actions">
      <button id="viewToggle" class="btn btn-icon" title="Cambiar vista">☰</button>
      <button id="uploadBtn" class="btn btn-primary">↑ Subir a la Bóveda</button>
    </div>
  </div>
</header>

<main class="shell">
  <div id="breadcrumbs" class="breadcrumbs"></div>

  <div class="toolbar">
    <div class="toolbar-row">
      <div class="search-wrap">
        <span class="search-ico">⌕</span>
        <input id="searchInput" type="search" placeholder="Buscar vídeos, imágenes o archivos…">
      </div>
      <select id="sizeFilter" class="ctl" aria-label="Filtrar por tamaño">
        <option value="all">Tamaño: Todos</option>
        <option value="small">&lt; 50 MB</option>
        <option value="medium">50 – 500 MB</option>
        <option value="large">&gt; 500 MB</option>
      </select>
      <select id="dateFilter" class="ctl" aria-label="Filtrar por fecha">
        <option value="all">Fecha: Todas</option>
        <option value="today">Hoy</option>
        <option value="7d">Últimos 7 días</option>
        <option value="30d">Últimos 30 días</option>
      </select>
      <select id="sortSelect" class="ctl" aria-label="Ordenar">
        <option value="name">Orden: Nombre</option>
        <option value="newest">Más recientes</option>
        <option value="largest">Más grandes</option>
      </select>
    </div>
    <div class="pills" id="typePills">
      <button class="pill active" data-type="ALL">Todos</button>
      <button class="pill" data-type="VIDEO">Vídeos</button>
      <button class="pill" data-type="IMAGE">Imágenes</button>
      <button class="pill" data-type="AUDIO">Audio</button>
      <button class="pill" data-type="DOCUMENT">Documentos</button>
    </div>
  </div>

  <div class="stats-line">
    <span id="countLabel">Cargando…</span>
    <span id="pathHint"></span>
  </div>

  <div id="content"></div>
</main>

<!-- Confirm Delete Modal -->
<div id="deleteModal" class="modal-bg">
  <div class="modal">
    <h2>Borrar archivo</h2>
    <p id="deleteMsg">¿Seguro que quieres borrar este archivo? Esta acción no se puede deshacer.</p>
    <div class="modal-btns">
      <button class="btn" id="cancelDeleteBtn">Cancelar</button>
      <button class="btn btn-primary" id="confirmDeleteBtn">Borrar definitivamente</button>
    </div>
  </div>
</div>

<!-- Rename Modal -->
<div id="renameModal" class="modal-bg">
  <div class="modal">
    <h2>Renombrar archivo</h2>
    <p>Escribe el nuevo nombre incluyendo la extensión (por ejemplo, <strong>.mp4</strong>).</p>
    <input id="renameInput" type="text" class="search" style="width:100%;margin-top:4px;" placeholder="video.mp4">
    <div style="display:flex;gap:6px;flex-wrap:wrap;margin-top:10px;">
      <button type="button" class="pill ext-chip" data-ext=".mp4">.mp4</button>
      <button type="button" class="pill ext-chip" data-ext=".mkv">.mkv</button>
      <button type="button" class="pill ext-chip" data-ext=".webm">.webm</button>
      <button type="button" class="pill ext-chip" data-ext=".jpg">.jpg</button>
    </div>
    <div class="modal-btns">
      <button class="btn" id="cancelRenameBtn">Cancelar</button>
      <button class="btn btn-primary" id="confirmRenameBtn">Guardar</button>
    </div>
  </div>
</div>

<!-- Upload Modal -->
<div id="uploadModal" class="modal-bg">
  <div class="modal">
    <h2>Subir archivos a la Bóveda</h2>
    <p>Se guardarán directamente en <strong>/Bóveda</strong> del anfitrión en modo privado.</p>
    <div id="dropzone" class="dropzone">
      <div style="font-size:28px;margin-bottom:6px;">↑</div>
      <div style="font-weight:700;font-size:14px;">Toca para elegir o arrastra aquí</div>
      <div style="font-size:12px;color:var(--muted);margin-top:4px;">Soporta vídeos grandes y varios archivos a la vez</div>
      <input id="fileInput" type="file" multiple style="display:none;">
    </div>
    <div id="uploadList" class="upload-list"></div>
    <div class="modal-btns">
      <button class="btn" id="closeUploadBtn">Cerrar</button>
    </div>
  </div>
</div>

<!-- Image Lightbox Modal -->
<div id="imgModal" class="modal-bg">
  <div style="width:100%;max-width:980px;text-align:center;">
    <img id="lightboxImg" class="lightbox-img" alt="">
    <div style="margin-top:12px;display:flex;gap:8px;justify-content:center;flex-wrap:wrap;">
      <a id="lightboxDownload" class="btn btn-primary" download>↓ Descargar</a>
      <button id="lightboxDelete" class="btn">Borrar</button>
      <button id="lightboxClose" class="btn">Cerrar</button>
    </div>
  </div>
</div>

<div id="toast" class="toast"></div>

<script>
const state = {
  path: "$safeInitPath" || "/",
  entries: [],
  viewMode: localStorage.getItem("nl_view") || "grid",
  typeFilter: "ALL",
  sizeFilter: "all",
  dateFilter: "all",
  sort: "name",
  search: "",
  deleteTarget: null,
  renameTarget: null,
  lightboxEntry: null
};

const $ = (id) => document.getElementById(id);

function fmtSize(b){
  if(b == null || b < 0) return "—";
  if(b < 1024) return b + " B";
  const kb = b / 1024;
  if(kb < 1024) return kb.toFixed(1) + " KB";
  const mb = kb / 1024;
  if(mb < 1024) return mb.toFixed(1) + " MB";
  return (mb / 1024).toFixed(2) + " GB";
}

function fmtDate(ms){
  if(!ms) return "";
  try{
    return new Date(ms).toLocaleDateString("es-ES",{day:"2-digit",month:"short",year:"numeric"});
  }catch(_){return "";}
}

function fmtDur(ms){
  if(!ms || ms <= 0) return "";
  const totalSec = Math.floor(ms / 1000);
  const h = Math.floor(totalSec / 3600);
  const m = Math.floor((totalSec % 3600) / 60);
  const s = totalSec % 60;
  if(h > 0) return h + ":" + String(m).padStart(2,"0") + ":" + String(s).padStart(2,"0");
  return m + ":" + String(s).padStart(2,"0");
}

function showToast(msg){
  const t = $("toast");
  t.textContent = msg;
  t.classList.add("show");
  clearTimeout(showToast._timer);
  showToast._timer = setTimeout(()=>t.classList.remove("show"), 2600);
}

function glyphFor(entry){
  if(entry.isDirectory) return entry.inVault ? "LOCK" : "DIR";
  if(entry.mediaKind === "VIDEO") return "VID";
  if(entry.mediaKind === "IMAGE") return "IMG";
  if(entry.mediaKind === "AUDIO") return "AUD";
  return "DOC";
}

async function loadStorage(){
  try{
    const res = await fetch("/api/storage");
    if(!res.ok) return;
    const d = await res.json();
    $("storagePill").textContent = "Bóveda: " + fmtSize(d.usedBytes) + " • Libre: " + fmtSize(d.freeBytes);
  }catch(_){}
}

async function loadDir(path){
  state.path = path || "/";
  history.replaceState(null, "", "/browse?path=" + encodeURIComponent(state.path));
  $("countLabel").textContent = "Cargando…";
  $("pathHint").textContent = state.path;
  renderBreadcrumbs();
  try{
    const res = await fetch("/api/list?path=" + encodeURIComponent(state.path));
    if(!res.ok) throw new Error("No se pudo abrir esta carpeta");
    const data = await res.json();
    state.entries = Array.isArray(data.entries) ? data.entries : [];
    render();
  }catch(err){
    const c = $("content");
    c.innerHTML = "";
    const box = document.createElement("div");
    box.className = "empty";
    const h = document.createElement("h3");
    h.textContent = "Error al cargar";
    const p = document.createElement("p");
    p.textContent = err.message;
    box.append(h, p);
    c.appendChild(box);
  }
}

function renderBreadcrumbs(){
  const bc = $("breadcrumbs");
  bc.innerHTML = "";
  const rootBtn = document.createElement("button");
  rootBtn.className = "crumb" + (state.path === "/" ? " active" : "");
  rootBtn.textContent = "Inicio";
  rootBtn.onclick = () => loadDir("/");
  bc.appendChild(rootBtn);

  const parts = state.path.split("/").filter(Boolean);
  let acc = "";
  parts.forEach((seg, idx) => {
    acc += "/" + seg;
    const target = acc;
    const sep = document.createElement("span");
    sep.className = "sep";
    sep.textContent = "/";
    const btn = document.createElement("button");
    btn.className = "crumb" + (idx === parts.length - 1 ? " active" : "");
    btn.textContent = seg;
    btn.onclick = () => loadDir(target);
    bc.append(sep, btn);
  });
}

function getFiltered(){
  const now = Date.now();
  const q = state.search.trim().toLowerCase();
  return state.entries
    .filter(e => {
      if(q && !e.name.toLowerCase().includes(q)) return false;
      if(!e.isDirectory){
        if(state.typeFilter !== "ALL" && e.mediaKind !== state.typeFilter) return false;
        const mb = e.size / (1024*1024);
        if(state.sizeFilter === "small" && mb >= 50) return false;
        if(state.sizeFilter === "medium" && (mb < 50 || mb > 500)) return false;
        if(state.sizeFilter === "large" && mb <= 500) return false;
        if(state.dateFilter !== "all" && e.modified){
          const ageDays = (now - e.modified) / 86400000;
          if(state.dateFilter === "today" && ageDays > 1) return false;
          if(state.dateFilter === "7d" && ageDays > 7) return false;
          if(state.dateFilter === "30d" && ageDays > 30) return false;
        }
      } else if(state.typeFilter !== "ALL" || state.sizeFilter !== "all" || state.dateFilter !== "all"){
        return false;
      }
      return true;
    })
    .sort((a, b) => {
      if(a.isDirectory !== b.isDirectory) return a.isDirectory ? -1 : 1;
      if(a.inVault !== b.inVault && state.path === "/") return a.inVault ? -1 : 1;
      if(state.sort === "newest") return (b.modified || 0) - (a.modified || 0);
      if(state.sort === "largest") return (b.size || 0) - (a.size || 0);
      return a.name.localeCompare(b.name, "es");
    });
}

function openEntry(entry){
  if(entry.isDirectory){
    loadDir(entry.path);
  } else if(entry.mediaKind === "VIDEO"){
    window.location.href = "/watch?path=" + encodeURIComponent(entry.path);
  } else if(entry.mediaKind === "IMAGE"){
    state.lightboxEntry = entry;
    $("lightboxImg").src = "/stream?path=" + encodeURIComponent(entry.path);
    $("lightboxImg").alt = entry.name;
    $("lightboxDownload").href = "/download?path=" + encodeURIComponent(entry.path);
    $("lightboxDelete").style.display = entry.canDelete ? "inline-flex" : "none";
    $("imgModal").classList.add("open");
  } else {
    window.location.href = "/stream?path=" + encodeURIComponent(entry.path);
  }
}

function askDelete(entry){
  state.deleteTarget = entry;
  $("deleteMsg").textContent = "¿Seguro que quieres borrar \"" + entry.name + "\"? Esta acción no se puede deshacer.";
  $("deleteModal").classList.add("open");
}

function buildThumbElement(entry, cls){
  const wrap = document.createElement("div");
  wrap.className = cls;
  wrap.onclick = () => openEntry(entry);

  if(!entry.isDirectory && (entry.mediaKind === "VIDEO" || entry.mediaKind === "IMAGE") && entry.thumbUrl){
    const img = document.createElement("img");
    img.loading = "lazy";
    img.alt = entry.name;
    img.src = entry.thumbUrl;
    img.onerror = () => {
      img.remove();
      const g = document.createElement("span");
      g.className = "badge";
      g.style.position = "static";
      g.textContent = glyphFor(entry);
      wrap.appendChild(g);
    };
    wrap.appendChild(img);
  } else {
    const g = document.createElement("span");
    g.style.fontFamily = "ui-monospace,monospace";
    g.style.fontWeight = "800";
    g.style.fontSize = entry.isDirectory ? "13px" : "11px";
    g.style.letterSpacing = "1px";
    g.style.color = "#fff";
    g.textContent = glyphFor(entry);
    wrap.appendChild(g);
  }

  if(cls === "thumb"){
    if(entry.isDirectory && entry.inVault){
      const b = document.createElement("span");
      b.className = "badge-tl";
      b.textContent = "PRIVADA";
      wrap.appendChild(b);
    } else if(entry.mediaKind === "VIDEO"){
      const b = document.createElement("span");
      b.className = "badge";
      b.textContent = entry.durationMs > 0 ? fmtDur(entry.durationMs) : "VÍDEO";
      wrap.appendChild(b);
    }
  }
  return wrap;
}

function render(){
  $("viewToggle").textContent = state.viewMode === "grid" ? "☰" : "⊞";
  const items = getFiltered();
  $("countLabel").textContent = items.length + " elemento(s)";
  const container = $("content");
  container.innerHTML = "";

  if(items.length === 0){
    const empty = document.createElement("div");
    empty.className = "empty";
    const h = document.createElement("h3");
    h.textContent = "Sin elementos para mostrar";
    const p = document.createElement("p");
    p.textContent = state.entries.length === 0
      ? "Esta carpeta está vacía. Sube archivos a la Bóveda desde el botón superior."
      : "Prueba cambiando el filtro o la búsqueda.";
    empty.append(h, p);
    container.appendChild(empty);
    return;
  }

  const wrapper = document.createElement("div");
  wrapper.className = state.viewMode === "grid" ? "grid" : "list";

  items.forEach(entry => {
    if(state.viewMode === "grid"){
      const card = document.createElement("div");
      card.className = "card";
      card.appendChild(buildThumbElement(entry, "thumb"));

      const body = document.createElement("div");
      body.className = "card-body";
      const nm = document.createElement("div");
      nm.className = "name";
      nm.textContent = entry.name;
      nm.onclick = () => openEntry(entry);

      const mt = document.createElement("div");
      mt.className = "meta";
      mt.textContent = entry.isDirectory
        ? (entry.inVault ? "Bóveda • " + fmtSize(entry.size) : "Carpeta")
        : fmtSize(entry.size) + (entry.modified ? " • " + fmtDate(entry.modified) : "");

      body.append(nm, mt);

      if(!entry.isDirectory){
        const acts = document.createElement("div");
        acts.className = "actions";
        const dl = document.createElement("a");
        dl.className = "btn btn-sm";
        dl.href = "/download?path=" + encodeURIComponent(entry.path);
        dl.setAttribute("download", entry.name);
        dl.textContent = "↓ Descargar";
        acts.appendChild(dl);

        if(entry.canDelete){
          const ren = document.createElement("button");
          ren.className = "btn btn-sm";
          ren.textContent = "Renombrar";
          ren.onclick = () => askRename(entry);
          acts.appendChild(ren);

          const del = document.createElement("button");
          del.className = "btn btn-sm";
          del.textContent = "Borrar";
          del.onclick = () => askDelete(entry);
          acts.appendChild(del);
        }
        body.appendChild(acts);
      }

      card.appendChild(body);
      wrapper.appendChild(card);
    } else {
      const row = document.createElement("div");
      row.className = "row";
      row.appendChild(buildThumbElement(entry, "row-thumb"));

      const info = document.createElement("div");
      info.className = "row-info";
      info.onclick = () => openEntry(entry);
      const nm = document.createElement("div");
      nm.className = "name";
      nm.textContent = entry.name;
      const mt = document.createElement("div");
      mt.className = "meta";
      mt.textContent = entry.isDirectory
        ? (entry.inVault ? "Bóveda privada • " + fmtSize(entry.size) : "Carpeta")
        : fmtSize(entry.size) + (entry.durationMs > 0 ? " • " + fmtDur(entry.durationMs) : "") + (entry.modified ? " • " + fmtDate(entry.modified) : "");
      info.append(nm, mt);
      row.appendChild(info);

      if(!entry.isDirectory){
        const acts = document.createElement("div");
        acts.className = "row-actions";
        const dl = document.createElement("a");
        dl.className = "btn btn-sm";
        dl.href = "/download?path=" + encodeURIComponent(entry.path);
        dl.setAttribute("download", entry.name);
        dl.textContent = "↓ Descargar";
        acts.appendChild(dl);
        if(entry.canDelete){
          const ren = document.createElement("button");
          ren.className = "btn btn-sm";
          ren.textContent = "Renombrar";
          ren.onclick = () => askRename(entry);
          acts.appendChild(ren);

          const del = document.createElement("button");
          del.className = "btn btn-sm";
          del.textContent = "Borrar";
          del.onclick = () => askDelete(entry);
          acts.appendChild(del);
        }
        row.appendChild(acts);
      }
      wrapper.appendChild(row);
    }
  });

  container.appendChild(wrapper);
}

// Events
$("viewToggle").onclick = () => {
  state.viewMode = state.viewMode === "grid" ? "list" : "grid";
  localStorage.setItem("nl_view", state.viewMode);
  render();
};
$("searchInput").oninput = (e) => { state.search = e.target.value; render(); };
$("sizeFilter").onchange = (e) => { state.sizeFilter = e.target.value; render(); };
$("dateFilter").onchange = (e) => { state.dateFilter = e.target.value; render(); };
$("sortSelect").onchange = (e) => { state.sort = e.target.value; render(); };
document.querySelectorAll("#typePills .pill").forEach(btn => {
  btn.onclick = () => {
    document.querySelectorAll("#typePills .pill").forEach(b => b.classList.remove("active"));
    btn.classList.add("active");
    state.typeFilter = btn.dataset.type;
    render();
  };
});

// Delete modal
$("cancelDeleteBtn").onclick = () => { state.deleteTarget = null; $("deleteModal").classList.remove("open"); };
$("confirmDeleteBtn").onclick = async () => {
  const target = state.deleteTarget;
  if(!target) return;
  $("confirmDeleteBtn").disabled = true;
  try{
    const res = await fetch("/api/file?path=" + encodeURIComponent(target.path), { method: "DELETE" });
    const data = await res.json().catch(()=>({ok:false,error:"Error del servidor"}));
    if(!res.ok || !data.ok) throw new Error(data.error || "No se pudo borrar");
    $("deleteModal").classList.remove("open");
    $("imgModal").classList.remove("open");
    showToast("Archivo eliminado");
    state.entries = state.entries.filter(e => e.path !== target.path);
    render();
    loadStorage();
  }catch(err){
    showToast(err.message);
  }finally{
    $("confirmDeleteBtn").disabled = false;
    state.deleteTarget = null;
  }
};

// Rename modal
function askRename(entry){
  state.renameTarget = entry;
  $("renameInput").value = entry.name || "";
  $("renameModal").classList.add("open");
  setTimeout(() => $("renameInput").focus(), 50);
}
document.querySelectorAll(".ext-chip").forEach(btn => {
  btn.onclick = () => {
    const ext = btn.dataset.ext;
    const cur = ($("renameInput").value || "").trim();
    const dot = cur.lastIndexOf(".");
    const base = dot > 0 ? cur.substring(0, dot) : cur;
    $("renameInput").value = (base || "video") + ext;
  };
});
$("cancelRenameBtn").onclick = () => { state.renameTarget = null; $("renameModal").classList.remove("open"); };
$("confirmRenameBtn").onclick = async () => {
  const target = state.renameTarget;
  const newName = ($("renameInput").value || "").trim();
  if(!target || !newName) return;
  $("confirmRenameBtn").disabled = true;
  try{
    const url = "/api/rename?path=" + encodeURIComponent(target.path) + "&newName=" + encodeURIComponent(newName);
    const res = await fetch(url, { method: "POST" });
    const data = await res.json().catch(()=>({ok:false,error:"Error del servidor"}));
    if(!res.ok || !data.ok) throw new Error(data.error || "No se pudo renombrar");
    $("renameModal").classList.remove("open");
    showToast("Renombrado a " + (data.name || newName));
    loadDir(state.path);
  }catch(err){
    showToast(err.message);
  }finally{
    $("confirmRenameBtn").disabled = false;
    state.renameTarget = null;
  }
};

// Lightbox modal
$("lightboxClose").onclick = () => $("imgModal").classList.remove("open");
$("lightboxDelete").onclick = () => { if(state.lightboxEntry) askDelete(state.lightboxEntry); };
$("imgModal").onclick = (e) => { if(e.target.id === "imgModal") $("imgModal").classList.remove("open"); };

// Upload modal
$("uploadBtn").onclick = () => $("uploadModal").classList.add("open");
$("closeUploadBtn").onclick = () => $("uploadModal").classList.remove("open");
const dz = $("dropzone");
dz.onclick = () => $("fileInput").click();
dz.ondragover = (e) => { e.preventDefault(); dz.classList.add("drag"); };
dz.ondragleave = () => dz.classList.remove("drag");
dz.ondrop = (e) => {
  e.preventDefault();
  dz.classList.remove("drag");
  if(e.dataTransfer.files && e.dataTransfer.files.length) uploadFiles(e.dataTransfer.files);
};
$("fileInput").onchange = (e) => {
  if(e.target.files && e.target.files.length) uploadFiles(e.target.files);
  e.target.value = "";
};

function uploadFiles(fileList){
  const list = $("uploadList");
  Array.from(fileList).forEach(file => {
    const item = document.createElement("div");
    item.className = "up-item";
    const top = document.createElement("div");
    top.className = "up-top";
    const nm = document.createElement("span");
    nm.textContent = file.name;
    nm.style.overflow = "hidden";
    nm.style.textOverflow = "ellipsis";
    nm.style.whiteSpace = "nowrap";
    const pct = document.createElement("span");
    pct.textContent = "0%";
    pct.style.fontFamily = "ui-monospace,monospace";
    top.append(nm, pct);
    const bar = document.createElement("div");
    bar.className = "bar";
    const fill = document.createElement("div");
    bar.appendChild(fill);
    item.append(top, bar);
    list.prepend(item);

    const xhr = new XMLHttpRequest();
    xhr.open("POST", "/api/upload?name=" + encodeURIComponent(file.name), true);
    xhr.upload.onprogress = (ev) => {
      if(ev.lengthComputable){
        const p = Math.round((ev.loaded / ev.total) * 100);
        pct.textContent = p + "%";
        fill.style.width = p + "%";
      }
    };
    xhr.onload = () => {
      if(xhr.status >= 200 && xhr.status < 300){
        pct.textContent = "Listo";
        fill.style.width = "100%";
        showToast("Subido a la Bóveda: " + file.name);
        loadStorage();
        if(state.path.toLowerCase().includes("bóveda") || state.path === "/"){
          loadDir(state.path);
        }
      } else {
        pct.textContent = "Error";
        showToast("Error al subir " + file.name);
      }
    };
    xhr.onerror = () => { pct.textContent = "Error"; };
    xhr.send(file);
  });
}

document.addEventListener("keydown", (e) => {
  if(e.key === "Escape"){
    $("imgModal").classList.remove("open");
    $("deleteModal").classList.remove("open");
    $("uploadModal").classList.remove("open");
  }
});

loadStorage();
loadDir(state.path);
</script>
</body>
</html>
        """.trimIndent()
    }

    fun playerPage(
        serverName: String,
        entry: VirtualFileEntry,
        parentPath: String
    ): String {
        val safeTitle = escapeHtml(entry.name)
        val safeServer = escapeHtml(serverName)
        val safePathJs = escapeJsString(entry.virtualPath)
        val safeParentJs = escapeJsString(parentPath)
        val encPath = java.net.URLEncoder.encode(entry.virtualPath, "UTF-8")
        val encParent = java.net.URLEncoder.encode(parentPath, "UTF-8")
        val canDelJs = if (entry.canDelete) "true" else "false"

        return """
<!DOCTYPE html>
<html lang="es">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>$safeTitle — $safeServer</title>
<style>
:root{--bg:#000000;--card:#0E0E0E;--elev:#171717;--border:#2A2A2A;--text:#FFFFFF;--muted:#A3A3A3;}
*{box-sizing:border-box;}
body{margin:0;background:var(--bg);color:var(--text);font-family:system-ui,-apple-system,sans-serif;min-height:100vh;display:flex;flex-direction:column;}
header{position:sticky;top:0;z-index:30;padding:10px 16px;background:rgba(10,10,10,0.95);backdrop-filter:blur(10px);border-bottom:1px solid var(--border);display:flex;align-items:center;justify-content:space-between;gap:10px;flex-wrap:wrap;}
.left{display:flex;align-items:center;gap:10px;min-width:0;flex:1;}
.title{font-weight:700;font-size:14px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;}
.hdr-btns{display:flex;gap:8px;flex-wrap:wrap;align-items:center;}
.btn{border:1px solid var(--border);background:#000;color:#fff;border-radius:9px;padding:7px 11px;font-size:12px;font-weight:600;cursor:pointer;text-decoration:none;display:inline-flex;align-items:center;gap:5px;white-space:nowrap;}
.btn:hover{background:var(--elev);border-color:#737373;}
.btn:disabled{opacity:.36;cursor:not-allowed;}
.btn-primary{background:#fff;color:#000;border-color:#fff;}
.btn-primary:hover{background:#e5e5e5;}
.btn.active{background:#fff;color:#000;border-color:#fff;}

/* YouTube-style theater layout */
.workspace{flex:1;display:grid;grid-template-columns:minmax(0,1fr) 340px;gap:16px;padding:16px;max-width:1680px;width:100%;margin:0 auto;align-items:start;}
.workspace.panel-closed{grid-template-columns:minmax(0,1fr);}
.stage{display:flex;flex-direction:column;gap:12px;min-width:0;}
.player-wrap{position:relative;width:100%;background:#000;border:1px solid var(--border);border-radius:14px;overflow:hidden;}
video{display:block;width:100%;max-height:74vh;background:#000;outline:none;}
.autoplay-toast{position:absolute;right:14px;bottom:56px;background:rgba(14,14,14,0.95);border:1px solid #fff;border-radius:12px;padding:10px 14px;display:none;align-items:center;gap:10px;z-index:10;max-width:340px;}
.autoplay-toast.show{display:flex;}
.autoplay-info{font-size:12px;min-width:0;flex:1;}
.autoplay-info strong{display:block;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;}
.controls{background:var(--card);border:1px solid var(--border);border-radius:14px;padding:12px 14px;display:flex;justify-content:space-between;align-items:center;gap:10px;flex-wrap:wrap;}
.group{display:flex;align-items:center;gap:6px;flex-wrap:wrap;}
.chip{border:1px solid var(--border);background:#000;color:var(--muted);padding:6px 11px;border-radius:999px;font-size:12px;font-weight:700;cursor:pointer;font-family:ui-monospace,monospace;}
.chip:hover{color:#fff;border-color:#737373;}
.chip.active{background:#fff;color:#000;border-color:#fff;}
.meta-bar{display:flex;justify-content:space-between;align-items:center;gap:10px;flex-wrap:wrap;padding:0 2px;}
.hint{font-size:11px;color:var(--muted);font-family:ui-monospace,monospace;}

/* Collapsible Up Next Sidebar */
.sidebar{background:var(--card);border:1px solid var(--border);border-radius:14px;display:flex;flex-direction:column;max-height:calc(100vh - 96px);position:sticky;top:72px;overflow:hidden;}
.workspace.panel-closed .sidebar{display:none;}
.sb-head{padding:12px 14px;border-bottom:1px solid var(--border);display:flex;align-items:center;justify-content:space-between;gap:8px;}
.sb-title{font-size:14px;font-weight:700;}
.sb-sub{font-size:11px;color:var(--muted);font-family:ui-monospace,monospace;margin-top:2px;}
.sb-head-actions{display:flex;align-items:center;gap:6px;}
.auto-toggle{display:inline-flex;align-items:center;gap:5px;border:1px solid var(--border);border-radius:999px;padding:4px 9px;font-size:11px;font-weight:700;cursor:pointer;background:#000;color:var(--muted);}
.auto-toggle.on{background:#fff;color:#000;border-color:#fff;}
.sb-search{padding:8px 12px;border-bottom:1px solid var(--border);display:none;}
.sb-search.show{display:block;}
.sb-search input{width:100%;background:#000;color:#fff;border:1px solid var(--border);border-radius:8px;padding:7px 10px;font-size:12px;outline:none;}
.sb-search input:focus{border-color:#fff;}
.sb-list{overflow-y:auto;padding:8px;display:flex;flex-direction:column;gap:8px;flex:1;}
.sb-empty{padding:24px 12px;text-align:center;color:var(--muted);font-size:12px;}
.up-item{display:flex;gap:9px;padding:7px;border-radius:10px;border:1px solid transparent;text-decoration:none;color:inherit;cursor:pointer;background:transparent;transition:background .15s,border-color .15s;align-items:flex-start;}
.up-item:hover{background:var(--elev);border-color:var(--border);}
.up-item.active{background:rgba(255,255,255,0.10);border-color:#fff;}
.up-thumb{position:relative;width:112px;aspect-ratio:16/9;background:#000;border:1px solid var(--border);border-radius:7px;overflow:hidden;flex-shrink:0;display:flex;align-items:center;justify-content:center;color:var(--muted);font-size:11px;font-family:ui-monospace,monospace;}
.up-thumb img{width:100%;height:100%;object-fit:cover;display:block;}
.up-dur{position:absolute;right:4px;bottom:4px;background:rgba(0,0,0,0.85);color:#fff;font-size:10px;font-family:ui-monospace,monospace;padding:1px 5px;border-radius:4px;}
.up-now{position:absolute;left:4px;top:4px;background:#fff;color:#000;font-size:9px;font-weight:800;font-family:ui-monospace,monospace;padding:1px 5px;border-radius:4px;}
.up-info{min-width:0;flex:1;display:flex;flex-direction:column;gap:4px;}
.up-name{font-size:12px;font-weight:600;line-height:1.3;display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden;word-break:break-word;}
.up-meta{font-size:11px;color:var(--muted);font-family:ui-monospace,monospace;}

.modal-bg{position:fixed;inset:0;background:rgba(0,0,0,0.82);display:none;align-items:center;justify-content:center;padding:18px;z-index:50;}
.modal-bg.open{display:flex;}
.modal{background:var(--card);border:1px solid var(--border);border-radius:16px;max-width:420px;width:100%;padding:20px;}
.modal h2{margin:0 0 8px;font-size:17px;}
.modal p{margin:0 0 16px;font-size:13px;color:var(--muted);}
.modal-btns{display:flex;gap:8px;justify-content:flex-end;}

@media (max-width:960px){
  .workspace{grid-template-columns:minmax(0,1fr);padding:12px;}
  .sidebar{position:static;max-height:460px;}
  video{max-height:56vh;}
}
</style>
</head>
<body>
<header>
  <div class="left">
    <a class="btn" href="/browse?path=$encParent">← Volver</a>
    <span class="title">$safeTitle</span>
  </div>
  <div class="hdr-btns">
    <button class="btn" id="prevBtn" disabled>⟨ Anterior</button>
    <button class="btn" id="nextBtn" disabled>Siguiente ⟩</button>
    <button class="btn" id="togglePanelBtn" title="Mostrar u ocultar lista (L)">☰ Lista</button>
    <a class="btn btn-primary" href="/download?path=$encPath" download>↓ Descargar</a>
    <button class="btn" id="deleteBtn">Borrar</button>
  </div>
</header>

<div class="workspace" id="workspace">
  <section class="stage">
    <div class="player-wrap">
      <video id="player" controls autoplay playsinline src="/stream?path=$encPath"></video>
      <div class="autoplay-toast" id="autoplayToast">
        <div class="autoplay-info">
          <span style="color:var(--muted);font-size:11px;">Siguiente en <span id="autoCountdown">3</span>s…</span>
          <strong id="autoNextName"></strong>
        </div>
        <button class="btn" id="cancelAutoBtn" style="padding:5px 9px;">Cancelar</button>
      </div>
    </div>

    <div class="controls">
      <div class="group">
        <button class="chip" onclick="skip(-30)">-30s</button>
        <button class="chip" onclick="skip(-10)">-10s</button>
        <button class="chip" onclick="skip(10)">+10s</button>
        <button class="chip" onclick="skip(30)">+30s</button>
      </div>
      <div class="group" id="speedGroup">
        <button class="chip" data-speed="0.5">0.5×</button>
        <button class="chip" data-speed="0.75">0.75×</button>
        <button class="chip active" data-speed="1">1×</button>
        <button class="chip" data-speed="1.25">1.25×</button>
        <button class="chip" data-speed="1.5">1.5×</button>
        <button class="chip" data-speed="2">2×</button>
        <button class="chip" onclick="toggleFs()" title="Pantalla completa (F)">⛶</button>
      </div>
    </div>

    <div class="meta-bar">
      <span class="hint" id="queuePos"></span>
      <span class="hint">Espacio pausa • ←/→ ±10s • N/P vídeo • L lista • F completa</span>
    </div>
  </section>

  <aside class="sidebar" id="sidebar">
    <div class="sb-head">
      <div>
        <div class="sb-title">A continuación</div>
        <div class="sb-sub" id="sbCount">Cargando lista…</div>
      </div>
      <div class="sb-head-actions">
        <button class="auto-toggle" id="autoplayBtn" title="Reproducir automáticamente el siguiente vídeo">Auto</button>
        <button class="btn" id="closePanelBtn" style="padding:4px 8px;" title="Ocultar panel">×</button>
      </div>
    </div>
    <div class="sb-search" id="sbSearchWrap">
      <input id="sbSearchInput" type="text" placeholder="Filtrar en esta lista…">
    </div>
    <div class="sb-list" id="sbList">
      <div class="sb-empty">Cargando vídeos…</div>
    </div>
  </aside>
</div>

<div id="deleteModal" class="modal-bg">
  <div class="modal">
    <h2>Borrar vídeo</h2>
    <p>¿Eliminar permanentemente "$safeTitle"? Esta acción no se puede deshacer.</p>
    <div class="modal-btns">
      <button class="btn" onclick="document.getElementById('deleteModal').classList.remove('open')">Cancelar</button>
      <button class="btn btn-primary" id="confirmDeleteBtn">Borrar</button>
    </div>
  </div>
</div>

<script>
const video = document.getElementById("player");
const workspace = document.getElementById("workspace");
const togglePanelBtn = document.getElementById("togglePanelBtn");
const currentPath = "$safePathJs";
const parentPath = "$safeParentJs";
const canDelete = $canDelJs;
if(!canDelete) document.getElementById("deleteBtn").style.display = "none";

let playlist = [];
let currentIndex = -1;
let panelFilter = "";
let autoplayTimer = null;
let autoplayEnabled = localStorage.getItem("nl_autoplay") !== "0";

const storedPanel = localStorage.getItem("nl_upnext_open");
let panelOpen = storedPanel !== null ? storedPanel === "1" : (window.innerWidth > 960);

function applyPanelState(){
  workspace.classList.toggle("panel-closed", !panelOpen);
  togglePanelBtn.classList.toggle("active", panelOpen);
  localStorage.setItem("nl_upnext_open", panelOpen ? "1" : "0");
}
applyPanelState();

function togglePanel(){ panelOpen = !panelOpen; applyPanelState(); }
togglePanelBtn.onclick = togglePanel;
document.getElementById("closePanelBtn").onclick = () => { panelOpen = false; applyPanelState(); };

const autoplayBtn = document.getElementById("autoplayBtn");
function applyAutoplayState(){
  autoplayBtn.classList.toggle("on", autoplayEnabled);
  autoplayBtn.textContent = autoplayEnabled ? "Auto: ON" : "Auto: OFF";
  localStorage.setItem("nl_autoplay", autoplayEnabled ? "1" : "0");
}
applyAutoplayState();
autoplayBtn.onclick = () => { autoplayEnabled = !autoplayEnabled; applyAutoplayState(); cancelAutoAdvance(); };

function fmtSize(b){
  if(b == null || b < 0) return "";
  if(b < 1024) return b + " B";
  const kb = b / 1024;
  if(kb < 1024) return kb.toFixed(1) + " KB";
  const mb = kb / 1024;
  if(mb < 1024) return mb.toFixed(1) + " MB";
  return (mb / 1024).toFixed(2) + " GB";
}

function fmtDur(ms){
  if(!ms || ms <= 0) return "";
  const totalSec = Math.floor(ms / 1000);
  const h = Math.floor(totalSec / 3600);
  const m = Math.floor((totalSec % 3600) / 60);
  const s = totalSec % 60;
  return h > 0 ? h + ":" + String(m).padStart(2,"0") + ":" + String(s).padStart(2,"0") : m + ":" + String(s).padStart(2,"0");
}

function skip(sec){ video.currentTime = Math.max(0, Math.min(video.duration || 1e9, video.currentTime + sec)); }
function toggleFs(){
  if(document.fullscreenElement) document.exitFullscreen();
  else if(video.requestFullscreen) video.requestFullscreen();
}

function goToVideo(path){
  cancelAutoAdvance();
  window.location.href = "/watch?path=" + encodeURIComponent(path);
}

function cancelAutoAdvance(){
  if(autoplayTimer){ clearInterval(autoplayTimer); autoplayTimer = null; }
  document.getElementById("autoplayToast").classList.remove("show");
}
document.getElementById("cancelAutoBtn").onclick = cancelAutoAdvance;

video.onended = () => {
  if(!autoplayEnabled) return;
  if(currentIndex >= 0 && currentIndex < playlist.length - 1){
    const nextItem = playlist[currentIndex + 1];
    let left = 3;
    document.getElementById("autoNextName").textContent = nextItem.name;
    document.getElementById("autoCountdown").textContent = String(left);
    document.getElementById("autoplayToast").classList.add("show");
    autoplayTimer = setInterval(() => {
      left--;
      if(left <= 0){
        goToVideo(nextItem.path);
      } else {
        document.getElementById("autoCountdown").textContent = String(left);
      }
    }, 1000);
  }
};

document.querySelectorAll("#speedGroup [data-speed]").forEach(btn => {
  btn.onclick = () => {
    video.playbackRate = parseFloat(btn.dataset.speed);
    document.querySelectorAll("#speedGroup [data-speed]").forEach(b => b.classList.remove("active"));
    btn.classList.add("active");
  };
});

document.getElementById("deleteBtn").onclick = () => document.getElementById("deleteModal").classList.add("open");
document.getElementById("confirmDeleteBtn").onclick = async () => {
  const res = await fetch("/api/file?path=" + encodeURIComponent(currentPath), { method: "DELETE" });
  const data = await res.json().catch(()=>({ok:false}));
  if(res.ok && data.ok){
    window.location.href = "/browse?path=" + encodeURIComponent(parentPath);
  } else {
    alert(data.error || "No se pudo borrar el vídeo");
    document.getElementById("deleteModal").classList.remove("open");
  }
};

document.addEventListener("keydown", (e) => {
  if(e.target.tagName === "INPUT" || e.target.tagName === "TEXTAREA") return;
  if(e.code === "Space"){ e.preventDefault(); video.paused ? video.play() : video.pause(); }
  else if(e.code === "ArrowRight"){ e.preventDefault(); skip(10); }
  else if(e.code === "ArrowLeft"){ e.preventDefault(); skip(-10); }
  else if(e.key === "f" || e.key === "F"){ toggleFs(); }
  else if(e.key === "l" || e.key === "L"){ togglePanel(); }
  else if((e.key === "n" || e.key === "N") && currentIndex >= 0 && currentIndex < playlist.length - 1){ goToVideo(playlist[currentIndex + 1].path); }
  else if((e.key === "p" || e.key === "P") && currentIndex > 0){ goToVideo(playlist[currentIndex - 1].path); }
});

document.getElementById("sbSearchInput").oninput = (e) => {
  panelFilter = (e.target.value || "").trim().toLowerCase();
  renderSidebar();
};

function renderSidebar(){
  const listEl = document.getElementById("sbList");
  listEl.innerHTML = "";
  const filtered = panelFilter
    ? playlist.filter(v => (v.name || "").toLowerCase().includes(panelFilter))
    : playlist;

  if(!filtered.length){
    const empty = document.createElement("div");
    empty.className = "sb-empty";
    empty.textContent = panelFilter ? "Sin coincidencias" : "No hay más vídeos en esta carpeta";
    listEl.appendChild(empty);
    return;
  }

  let activeEl = null;
  filtered.forEach(item => {
    const isActive = item.path === currentPath;
    const link = document.createElement("a");
    link.className = "up-item" + (isActive ? " active" : "");
    link.href = "/watch?path=" + encodeURIComponent(item.path);

    const thumb = document.createElement("div");
    thumb.className = "up-thumb";
    if(item.thumbUrl){
      const img = document.createElement("img");
      img.src = item.thumbUrl;
      img.loading = "lazy";
      img.alt = "";
      img.onerror = () => { img.remove(); thumb.textContent = "VID"; };
      thumb.appendChild(img);
    } else {
      thumb.textContent = "VID";
    }
    if(isActive){
      const badge = document.createElement("span");
      badge.className = "up-now";
      badge.textContent = "AHORA";
      thumb.appendChild(badge);
    }
    if(item.durationMs > 0){
      const dur = document.createElement("span");
      dur.className = "up-dur";
      dur.textContent = fmtDur(item.durationMs);
      thumb.appendChild(dur);
    }

    const info = document.createElement("div");
    info.className = "up-info";
    const nm = document.createElement("div");
    nm.className = "up-name";
    nm.textContent = item.name;
    const mt = document.createElement("div");
    mt.className = "up-meta";
    mt.textContent = fmtSize(item.size);
    info.append(nm, mt);

    link.append(thumb, info);
    listEl.appendChild(link);
    if(isActive) activeEl = link;
  });

  if(activeEl && !panelFilter){
    setTimeout(() => { activeEl.scrollIntoView({ block: "nearest" }); }, 60);
  }
}

(async function loadSiblings(){
  try{
    const res = await fetch("/api/list?path=" + encodeURIComponent(parentPath));
    if(!res.ok) return;
    const data = await res.json();
    playlist = (data.entries || []).filter(e => !e.isDirectory && e.mediaKind === "VIDEO");
    currentIndex = playlist.findIndex(v => v.path === currentPath);

    const sbCount = document.getElementById("sbCount");
    const queuePos = document.getElementById("queuePos");
    if(playlist.length > 0 && currentIndex >= 0){
      const posTxt = (currentIndex + 1) + " / " + playlist.length + " vídeos";
      sbCount.textContent = posTxt;
      queuePos.textContent = "En reproducción: " + posTxt;
    } else {
      sbCount.textContent = playlist.length + " vídeo(s)";
    }

    if(playlist.length > 4){
      document.getElementById("sbSearchWrap").classList.add("show");
    }

    if(currentIndex > 0){
      const prev = document.getElementById("prevBtn");
      prev.disabled = false;
      prev.onclick = () => goToVideo(playlist[currentIndex - 1].path);
    }
    if(currentIndex >= 0 && currentIndex < playlist.length - 1){
      const next = document.getElementById("nextBtn");
      next.disabled = false;
      next.onclick = () => goToVideo(playlist[currentIndex + 1].path);
    }
    renderSidebar();
  }catch(_){
    document.getElementById("sbCount").textContent = "No disponible";
  }
})();
</script>
</body>
</html>
        """.trimIndent()
    }

    private fun escapeHtml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")

    private fun escapeJsString(text: String): String = text
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", "\\n")
        .replace("\r", "")
        .replace("<", "\\u003C")
        .replace(">", "\\u003E")
}
