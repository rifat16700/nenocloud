'use strict';
// Índice da unidade: árvore de pastas/arquivos -> mensagens do Telegram.
// Guardado em JSON local e com backup no próprio canal (ver telegram.js).
const fs = require('fs');
const path = require('path');

function norm(p) {
  p = String(p || '/').replace(/\\/g, '/');
  const parts = [];
  for (const seg of p.split('/')) {
    if (!seg || seg === '.') continue;
    if (seg === '..') parts.pop();
    else parts.push(seg);
  }
  return '/' + parts.join('/');
}
const keyOf = (p) => norm(p).toLowerCase(); // Windows: nomes sem diferenciar maiúsculas
const parentOf = (p) => { const n = norm(p); const i = n.lastIndexOf('/'); return i <= 0 ? '/' : n.slice(0, i); };
const baseOf = (p) => { const n = norm(p); return n.slice(n.lastIndexOf('/') + 1); };
/** Identifica a mensagem de uma parte: "tdc:12" (canal principal), "c123:45" (canal), "self:9" (Mensagens Salvas)... */
const tagParte = (pt) => (pt.chat ? (pt.chat.type === 'self' ? 'self' : (pt.chat.type === 'channel' ? 'c' : pt.chat.type === 'chat' ? 'g' : 'u') + pt.chat.id) + ':' + pt.msgId : 'tdc:' + pt.msgId);

class IndexStore {
  constructor(file) {
    this.file = file;
    this.nodes = new Map();   // key -> node
    this.children = new Map(); // key da pasta -> Set(key filho)
    this.rev = 0;
    this.onChange = null;
    this._saveTimer = null;
    this._reset();
  }

  _reset() {
    this.nodes.clear(); this.children.clear();
    this.meta = {};
    const now = Date.now();
    this.nodes.set('/', { path: '/', type: 'dir', mtime: now, ctime: now });
    this.children.set('/', new Set());
  }

  load() {
    try {
      const data = JSON.parse(fs.readFileSync(this.file, 'utf8'));
      this.fromJSON(data);
      return true;
    } catch { return false; }
  }

  fromJSON(data) {
    this._reset();
    this.rev = data.rev || 0;
    this.meta = data.meta && typeof data.meta === 'object' ? data.meta : {};
    const list = (data.nodes || []).slice().sort((a, b) => a.path.length - b.path.length);
    for (const n of list) {
      if (n.path === '/') continue;
      this._insert(n);
    }
  }

  toJSON() {
    return { app: 'xerife-teledisco', version: 1, rev: this.rev, savedAt: Date.now(), nodes: [...this.nodes.values()], meta: this.meta };
  }

  _tomb(k, at) {
    if (!this.meta.tombstones) this.meta.tombstones = {};
    this.meta.tombstones[k] = at;
  }

  _clearTomb(k) {
    if (!this.meta.tombstones) return;
    delete this.meta.tombstones[k];
    if (!Object.keys(this.meta.tombstones).length) delete this.meta.tombstones;
  }

  clearTombstonesPrefix(p) {
    if (!this.meta.tombstones) return;
    const k = keyOf(p);
    const pre = k === '/' ? '/' : k + '/';
    for (const tk of Object.keys(this.meta.tombstones)) {
      if (tk === k || tk.startsWith(pre)) delete this.meta.tombstones[tk];
    }
    if (!Object.keys(this.meta.tombstones).length) delete this.meta.tombstones;
  }

  _insert(node) {
    const k = keyOf(node.path);
    const pk = keyOf(parentOf(node.path));
    if (!this.nodes.has(pk)) this.mkdirp(parentOf(node.path), true);
    this.nodes.set(k, node);
    this.children.get(pk).add(k);
    if (node.type === 'dir' && !this.children.has(k)) this.children.set(k, new Set());
  }

  changed() {
    this.rev++;
    clearTimeout(this._saveTimer);
    this._saveTimer = setTimeout(() => this.saveNow(), 500);
    if (this.onChange) this.onChange();
  }

  saveNow() {
    clearTimeout(this._saveTimer);
    fs.mkdirSync(path.dirname(this.file), { recursive: true });
    const tmp = this.file + '.tmp';
    fs.writeFileSync(tmp, JSON.stringify(this.toJSON()));
    fs.renameSync(tmp, this.file);
  }

  get(p) { return this.nodes.get(keyOf(p)) || null; }

  list(p) {
    const set = this.children.get(keyOf(p));
    if (!set) return [];
    return [...set].map((k) => this.nodes.get(k)).filter(Boolean);
  }

  mkdirp(p, silent) {
    const n = norm(p);
    if (n === '/') return this.nodes.get('/');
    const existing = this.get(n);
    if (existing) {
      if (existing.type !== 'dir') throw Object.assign(new Error('A file with that name already exists'), { code: 'ENOTDIR' });
      return existing;
    }
    this.mkdirp(parentOf(n), true);
    const now = Date.now();
    const node = { path: n, type: 'dir', mtime: now, ctime: now };
    this._insert(node);
    this._clearTomb(keyOf(n));
    if (!silent) this.changed(); else this.rev++;
    return node;
  }

  mkdir(p) {
    const n = norm(p);
    if (this.get(n)) throw Object.assign(new Error('Already exists'), { code: 'EEXIST' });
    const parent = this.get(parentOf(n));
    if (!parent || parent.type !== 'dir') throw Object.assign(new Error('Parent folder does not exist'), { code: 'ENOENT' });
    const node = this.mkdirp(n, true);
    this.changed();
    return node;
  }

  /** Grava/atualiza arquivo. Retorna as partes antigas (para apagar no Telegram se ficarem órfãs). */
  putFile(p, { size, parts, mtime }) {
    const n = norm(p);
    const parent = this.get(parentOf(n));
    if (!parent || parent.type !== 'dir') throw Object.assign(new Error('Parent folder does not exist'), { code: 'ENOENT' });
    const old = this.get(n);
    if (old && old.type === 'dir') throw Object.assign(new Error('It is a folder'), { code: 'EISDIR' });
    const now = Date.now();
    const node = { path: old ? old.path : n, type: 'file', size, parts, mtime: mtime || now, ctime: old ? old.ctime : now };
    if (old) this.nodes.set(keyOf(n), node); else this._insert(node);
    this._clearTomb(keyOf(n));
    this.changed();
    return old ? old.parts || [] : [];
  }

  /** Remove arquivo ou pasta (recursivo). Retorna todas as partes removidas. */
  remove(p) {
    const k = keyOf(p);
    if (k === '/') throw Object.assign(new Error('Cannot delete the root'), { code: 'EPERM' });
    const node = this.nodes.get(k);
    if (!node) throw Object.assign(new Error('Not found'), { code: 'ENOENT' });
    const removed = [];
    const now = Date.now();
    const walk = (key) => {
      const nd = this.nodes.get(key);
      if (!nd) return;
      if (nd.type === 'dir') for (const c of [...(this.children.get(key) || [])]) walk(c);
      else removed.push(...(nd.parts || []));
      this.nodes.delete(key);
      this.children.delete(key);
      this._tomb(key, now);
    };
    walk(k);
    this.children.get(keyOf(parentOf(node.path)))?.delete(k);
    this.changed();
    return removed;
  }

  /** Move/renomeia. Só mexe no índice: nada é reenviado ao Telegram. */
  move(from, to, overwrite) {
    const src = this.get(from);
    if (!src) throw Object.assign(new Error('Source does not exist'), { code: 'ENOENT' });
    const dst = norm(to);
    if (keyOf(dst) === keyOf(from) && src.path === dst) return [];
    if ((keyOf(dst) + '/').startsWith(keyOf(from) + '/') && keyOf(dst) !== keyOf(from)) {
      throw Object.assign(new Error('Cannot move a folder into itself'), { code: 'EINVAL' });
    }
    const parent = this.get(parentOf(dst));
    if (!parent || parent.type !== 'dir') throw Object.assign(new Error('Destination folder does not exist'), { code: 'ENOENT' });
    let removed = [];
    const existing = this.get(dst);
    if (existing && keyOf(dst) !== keyOf(from)) {
      if (!overwrite) throw Object.assign(new Error('Destination already exists'), { code: 'EEXIST' });
      removed = this.remove(dst);
    }
    // coleta subárvore
    const items = [];
    const walk = (key) => {
      const nd = this.nodes.get(key);
      items.push(nd);
      if (nd.type === 'dir') for (const c of this.children.get(key) || []) walk(c);
    };
    const srcKey = keyOf(from);
    walk(srcKey);
    const srcPath = src.path;
    // remove da árvore
    const now = Date.now();
    for (const nd of items) { const k = keyOf(nd.path); this.nodes.delete(k); this.children.delete(k); this._tomb(k, now); }
    this.children.get(keyOf(parentOf(srcPath)))?.delete(srcKey);
    // reinsere com novo caminho (pais antes dos filhos)
    for (const nd of items) {
      nd.path = dst + nd.path.slice(srcPath.length);
      this._insert(nd);
      this._clearTomb(keyOf(nd.path));
    }
    this.changed();
    return removed;
  }

  copy(from, to, overwrite) {
    const src = this.get(from);
    if (!src) throw Object.assign(new Error('Source does not exist'), { code: 'ENOENT' });
    const dst = norm(to);
    let removed = [];
    if (this.get(dst)) {
      if (!overwrite) throw Object.assign(new Error('Destination already exists'), { code: 'EEXIST' });
      removed = this.remove(dst);
    }
    const srcPath = src.path;
    const items = [];
    const walk = (key) => {
      const nd = this.nodes.get(key);
      items.push(nd);
      if (nd.type === 'dir') for (const c of this.children.get(key) || []) walk(c);
    };
    walk(keyOf(from));
    for (const nd of items) {
      const copy = JSON.parse(JSON.stringify(nd));
      copy.path = dst + nd.path.slice(srcPath.length);
      this._insert(copy); // cópia compartilha as mesmas mensagens (sem reenviar)
      this._clearTomb(keyOf(copy.path));
    }
    this.changed();
    return removed;
  }

  /** Mensagens ainda usadas por algum arquivo (cópias compartilham mensagens). Conjunto de tagParte. */
  usedTags() {
    const s = new Set();
    for (const n of this.nodes.values()) if (n.type === 'file') for (const pt of n.parts || []) s.add(tagParte(pt));
    if (this.meta && this.meta.recycleBin) {
      for (const item of Object.values(this.meta.recycleBin)) {
        for (const pt of item.parts || []) s.add(tagParte(pt));
      }
    }
    return s;
  }

  // ---------- NanoCloud Zero-Delete Recycle Bin (#deleted) ----------
  softDelete(p) {
    const k = keyOf(p);
    if (k === '/') throw Object.assign(new Error('Cannot delete the root'), { code: 'EPERM' });
    const node = this.nodes.get(k);
    if (!node) throw Object.assign(new Error('Not found'), { code: 'ENOENT' });
    if (!this.meta.recycleBin) this.meta.recycleBin = {};
    const now = Date.now();
    const removed = [];
    const walk = (key) => {
      const nd = this.nodes.get(key);
      if (!nd) return;
      if (nd.type === 'dir') {
        for (const c of [...(this.children.get(key) || [])]) walk(c);
      } else {
        const rk = `${nd.path}::${now}::${Math.random().toString(36).slice(2, 7)}`;
        this.meta.recycleBin[rk] = { ...JSON.parse(JSON.stringify(nd)), deletedAt: now, recycleKey: rk };
        removed.push(...(nd.parts || []));
      }
      this.nodes.delete(key);
      this.children.delete(key);
      this._tomb(key, now);
    };
    walk(k);
    this.children.get(keyOf(parentOf(node.path)))?.delete(k);
    this.changed();
    return removed;
  }

  listRecycleBin() {
    if (!this.meta || !this.meta.recycleBin) return [];
    return Object.values(this.meta.recycleBin).sort((a, b) => (b.deletedAt || 0) - (a.deletedAt || 0));
  }

  restore(recycleKey, overwrite = false) {
    if (!this.meta || !this.meta.recycleBin || !this.meta.recycleBin[recycleKey]) return null;
    const item = this.meta.recycleBin[recycleKey];
    let target = norm(item.path);
    if (!overwrite && this.get(target)) {
      const dot = target.lastIndexOf('.');
      const slash = target.lastIndexOf('/');
      const hasExt = dot > slash;
      const stem = hasExt ? target.slice(0, dot) : target;
      const ext = hasExt ? target.slice(dot) : '';
      let idx = 1;
      while (this.get(`${stem} (${idx})${ext}`)) idx++;
      target = `${stem} (${idx})${ext}`;
    }
    const restored = { ...JSON.parse(JSON.stringify(item)), path: target };
    delete restored.deletedAt;
    delete restored.recycleKey;
    this._insert(restored);
    this._clearTomb(keyOf(target));
    delete this.meta.recycleBin[recycleKey];
    if (!Object.keys(this.meta.recycleBin).length) delete this.meta.recycleBin;
    this.changed();
    return restored;
  }

  // ---------- NanoCloud Face ID Index (synced via #map_faces) ----------
  setFaces(p, faceIds) {
    const nd = this.get(p);
    if (!nd || nd.type !== 'file') return false;
    nd.faces = [...new Set((faceIds || []).map((x) => String(x || '').trim()).filter(Boolean))];
    this.changed();
    return true;
  }

  setFaceProfile(faceId, name, thumbMsgId) {
    const id = String(faceId || '').trim();
    if (!id) return false;
    if (!this.meta.faces) this.meta.faces = {};
    const prev = this.meta.faces[id] || { id, name: id, thumbMsgId: 0 };
    this.meta.faces[id] = {
      id,
      name: String(name || prev.name || id).trim(),
      thumbMsgId: thumbMsgId !== undefined ? Number(thumbMsgId) || 0 : prev.thumbMsgId || 0,
      updatedAt: Date.now(),
    };
    this.changed();
    return true;
  }

  listFaces() {
    const counts = new Map();
    for (const n of this.nodes.values()) {
      if (n.type !== 'file' || !Array.isArray(n.faces)) continue;
      for (const fid of n.faces) counts.set(fid, (counts.get(fid) || 0) + 1);
    }
    const profiles = (this.meta && this.meta.faces) || {};
    const ids = new Set([...Object.keys(profiles), ...counts.keys()]);
    return [...ids].map((id) => ({
      id,
      name: (profiles[id] && profiles[id].name) || id,
      thumbMsgId: (profiles[id] && profiles[id].thumbMsgId) || 0,
      count: counts.get(id) || 0,
    })).sort((a, b) => b.count - a.count || a.name.localeCompare(b.name));
  }

  searchByFaceOrName(query) {
    const q = String(query || '').trim().toLowerCase();
    const profiles = (this.meta && this.meta.faces) || {};
    const matchedIds = new Set();
    if (q) {
      for (const [id, prof] of Object.entries(profiles)) {
        if (id.toLowerCase().includes(q) || String(prof.name || '').toLowerCase().includes(q)) {
          matchedIds.add(id.toLowerCase());
        }
      }
      matchedIds.add(q);
    }
    const out = [];
    for (const n of this.nodes.values()) {
      if (n.type !== 'file') continue;
      if (!q) { out.push(n); continue; }
      const pathHit = n.path.toLowerCase().includes(q);
      const faceHit = Array.isArray(n.faces) && n.faces.some((f) => {
        const fl = String(f).toLowerCase();
        return fl.includes(q) || matchedIds.has(fl);
      });
      if (pathHit || faceHit) out.push(n);
    }
    return out.sort((a, b) => (b.mtime || 0) - (a.mtime || 0));
  }

  stats() {
    let files = 0, dirs = 0, bytes = 0;
    for (const n of this.nodes.values()) {
      if (n.type === 'file') { files++; bytes += n.size || 0; } else dirs++;
    }
    return { files, dirs: dirs - 1, bytes };
  }
}

module.exports = { IndexStore, norm, keyOf, parentOf, baseOf, tagParte };
