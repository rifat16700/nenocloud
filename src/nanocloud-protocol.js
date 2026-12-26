'use strict';

// Unified NanoCloud v2.2 protocol shared identically by PC (Tele2Drive) and Mobile (thecloud).
// Storage: 100% Telegram Saved Messages (zero extra channels created).
const MAX_CHUNK_BYTES = 1900 * 1024 * 1024; // 1.9 GB max per Telegram document (safe below 2 GB cap)
const UPLOAD_COOLDOWN_MS = 4000;            // Steady Anti-FloodWait pacing delay between uploads

const MAP_TAGS = {
  photos: '#map_photos',
  drive: '#map_drive',
  fullpc: '#map_fullpc',
  faces: '#map_faces',
};

const MAP_FILES = {
  photos: 'nanocloud-photos-map.json',
  drive: 'nanocloud-drive-map.json',
  fullpc: 'nanocloud-fullpc-map.json',
  faces: 'nanocloud-faces-map.json',
};

const PILLAR_HASHTAGS = {
  photos: '#photos',
  drive: '#drive',
  fullpc: '#fullpc',
};

const PHOTO_EXTS = new Set(['.jpg', '.jpeg', '.png', '.webp', '.gif', '.bmp', '.heic', '.heif']);
const VIDEO_EXTS = new Set(['.mp4', '.mkv', '.mov', '.avi', '.webm', '.m4v', '.3gp', '.wmv']);
const AUDIO_EXTS = new Set(['.mp3', '.m4a', '.aac', '.wav', '.flac', '.ogg', '.opus', '.wma']);

function extOf(p) {
  const s = String(p || '').toLowerCase();
  const i = s.lastIndexOf('.');
  return i >= 0 ? s.slice(i) : '';
}

function classifyMedia(p) {
  const e = extOf(p);
  if (PHOTO_EXTS.has(e)) return 'photo';
  if (VIDEO_EXTS.has(e)) return 'video';
  if (AUDIO_EXTS.has(e)) return 'audio';
  return 'file';
}

function sanitizePipeField(v) {
  return String(v || '').replace(/[|\r\n]+/g, ' ').trim();
}

function formatCompactDate(tsMs) {
  const d = new Date(tsMs || Date.now());
  const z = (n) => String(n).padStart(2, '0');
  return `${d.getUTCFullYear()}${z(d.getUTCMonth() + 1)}${z(d.getUTCDate())}`;
}

function inferPillarForPath(p) {
  const s = String(p || '').toLowerCase();
  if (s.startsWith('/fullpc/') || s.startsWith('/my pc/')) return 'fullpc';
  const kind = classifyMedia(p);
  if (s.startsWith('/photos/') || s.startsWith('/audio/') || kind === 'photo' || kind === 'video' || kind === 'audio') {
    return 'photos';
  }
  return 'drive';
}

function buildCaption({
  pillar = 'drive',
  deviceId = 'pc',
  serial = 0,
  category = 'd',
  timestampMs = Date.now(),
  filePath = '/',
  partIndex = 0,
  partTotal = 0,
  chunkGroupId = '',
  faceIds = [],
  isAutoSync = false,
  isDeleted = false,
}) {
  const p = PILLAR_HASHTAGS[pillar] ? pillar : 'drive';
  const fields = [
    '#nc',
    p,
    sanitizePipeField(deviceId),
    String(serial || 0),
    sanitizePipeField(category),
    formatCompactDate(timestampMs),
    sanitizePipeField(filePath).slice(0, 240),
  ];
  if (partTotal > 1 && partIndex > 0) {
    fields.push(`part:${partIndex}/${partTotal}`);
    if (chunkGroupId) fields.push(`cid:${sanitizePipeField(chunkGroupId)}`);
  }
  const cleanFaces = (faceIds || []).map((f) => sanitizePipeField(f)).filter(Boolean);
  if (cleanFaces.length) {
    fields.push(`faces:${cleanFaces.join(',')}`);
  }
  const tags = [PILLAR_HASHTAGS[p], isAutoSync ? '#autosync' : '#manual'];
  if (isDeleted) tags.push('#deleted');
  return `${fields.join('|')} ${tags.join(' ')}`.slice(0, 1000);
}

function parseCaption(caption) {
  const text = String(caption || '').trim();
  if (!text.startsWith('#nc|')) return null;
  const firstSpace = text.indexOf(' ');
  const body = firstSpace >= 0 ? text.slice(0, firstSpace) : text;
  const tagPart = firstSpace >= 0 ? text.slice(firstSpace + 1) : '';
  const parts = body.split('|');
  if (parts.length < 7) return null;

  const entry = {
    prefix: parts[0],
    pillar: parts[1] || 'drive',
    deviceId: parts[2] || '',
    serial: Number(parts[3]) || 0,
    category: parts[4] || 'd',
    dateCompact: parts[5] || '',
    path: parts[6] || '/',
    partIndex: 0,
    partTotal: 0,
    chunkGroupId: '',
    faceIds: [],
    hashtags: tagPart.split(/\s+/).filter((t) => t.startsWith('#')),
    isAutoSync: false,
    isDeleted: false,
  };
  for (let i = 7; i < parts.length; i++) {
    const seg = parts[i];
    if (seg.startsWith('part:')) {
      const m = /^part:(\d+)\/(\d+)$/.exec(seg);
      if (m) { entry.partIndex = Number(m[1]); entry.partTotal = Number(m[2]); }
    } else if (seg.startsWith('cid:')) {
      entry.chunkGroupId = seg.slice(4);
    } else if (seg.startsWith('faces:')) {
      entry.faceIds = seg.slice(6).split(',').map((s) => s.trim()).filter(Boolean);
    }
  }
  entry.isAutoSync = entry.hashtags.includes('#autosync');
  entry.isDeleted = entry.hashtags.includes('#deleted');
  return entry;
}

function markDeleted(caption) {
  const s = String(caption || '').trim();
  if (!s) return '#deleted';
  if (/(^|\s)#deleted(\s|$)/.test(s)) return s;
  return `${s} #deleted`.slice(0, 1000);
}

function restoreDeleted(caption) {
  return String(caption || '').replace(/(^|\s)#deleted(?=\s|$)/g, '').replace(/\s{2,}/g, ' ').trim();
}

function stripTagsForTelegram(caption) {
  const parsed = parseCaption(caption);
  if (!parsed) return String(caption || '').replace(/#(?:nc|photos|drive|fullpc|autosync|manual|deleted|map_\w+)\b/gi, '').trim();
  const base = parsed.path.split(/[\\/]/).pop() || '';
  return base;
}

function isMapCaption(caption) {
  const s = String(caption || '').trim();
  return Object.values(MAP_TAGS).some((t) => s === t || s.startsWith(t + ' '));
}

/**
 * Decodes android-v2 (thecloud) "td1:{...}" JSON captions so PC v2 reads Mobile uploads,
 * folder paths (including NanoDrive/People/<id>), audio, and Face IDs seamlessly.
 */
function parseTd1Caption(caption) {
  const s = String(caption || '').trim();
  if (!s.startsWith('td1:')) return null;
  try {
    const obj = JSON.parse(s.slice(4));
    if (!obj || typeof obj !== 'object') return null;
    const name = String(obj.n || '').trim();
    if (!name) return null;
    const rawFolder = String(obj.p || '').replace(/\\/g, '/').replace(/^\/+|\/+$/g, '');
    const fullPath = rawFolder ? `/${rawFolder}/${name}` : `/${name}`;
    const facesRaw = typeof obj.faces === 'string' ? obj.faces : '';
    const faces = facesRaw.split(',').map((f) => f.trim()).filter(Boolean);
    return {
      fileId: String(obj.id || ''),
      name,
      folderPath: rawFolder,
      path: fullPath,
      mimeType: String(obj.m || ''),
      size: Number(obj.s || 0),
      createdAt: Number(obj.ct || obj.mt || Date.now()),
      modifiedAt: Number(obj.mt || obj.ct || Date.now()),
      trashedAt: obj.tr ? Number(obj.tr) : null,
      partCount: Number(obj.pc || 0),
      partIndex: Number(obj.pi || 0),
      faces,
    };
  } catch {
    return null;
  }
}

function resolveRestoreConflictPath(originalPath, overwrite, existsFn) {
  if (overwrite || !existsFn(originalPath)) return originalPath;
  const dot = originalPath.lastIndexOf('.');
  const slash = Math.max(originalPath.lastIndexOf('/'), originalPath.lastIndexOf('\\'));
  const hasExt = dot > slash;
  const stem = hasExt ? originalPath.slice(0, dot) : originalPath;
  const ext = hasExt ? originalPath.slice(dot) : '';
  for (let i = 1; i <= 9999; i++) {
    const candidate = `${stem} (${i})${ext}`;
    if (!existsFn(candidate)) return candidate;
  }
  return `${stem} (${Date.now()})${ext}`;
}

module.exports = {
  MAX_CHUNK_BYTES,
  UPLOAD_COOLDOWN_MS,
  MAP_TAGS,
  MAP_FILES,
  PILLAR_HASHTAGS,
  classifyMedia,
  inferPillarForPath,
  sanitizePipeField,
  buildCaption,
  parseCaption,
  parseTd1Caption,
  markDeleted,
  restoreDeleted,
  stripTagsForTelegram,
  isMapCaption,
  resolveRestoreConflictPath,
};
