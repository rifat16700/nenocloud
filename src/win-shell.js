'use strict';

const { execFileSync } = require('child_process');

const REG_KEY = 'HKCU\\Software\\Classes\\*\\shell\\NanoCloudUpload';
const CMD_KEY = `${REG_KEY}\\command`;

function isContextMenuInstalled() {
  if (process.platform !== 'win32') return false;
  try {
    execFileSync('reg.exe', ['query', REG_KEY], { stdio: 'ignore', windowsHide: true });
    return true;
  } catch {
    return false;
  }
}

function installContextMenu(exePath) {
  if (process.platform !== 'win32') throw new Error('Windows Explorer menu is only available on Windows.');
  const cmd = `"${exePath}" --nc-upload "%1"`;
  execFileSync('reg.exe', ['add', REG_KEY, '/ve', '/d', 'Upload to NanoDrive', '/f'], { stdio: 'ignore', windowsHide: true });
  execFileSync('reg.exe', ['add', REG_KEY, '/v', 'Icon', '/d', `"${exePath}",0`, '/f'], { stdio: 'ignore', windowsHide: true });
  execFileSync('reg.exe', ['add', CMD_KEY, '/ve', '/d', cmd, '/f'], { stdio: 'ignore', windowsHide: true });
  return true;
}

function removeContextMenu() {
  if (process.platform !== 'win32') return false;
  try {
    execFileSync('reg.exe', ['delete', REG_KEY, '/f'], { stdio: 'ignore', windowsHide: true });
    return true;
  } catch {
    return false;
  }
}

module.exports = { isContextMenuInstalled, installContextMenu, removeContextMenu };
