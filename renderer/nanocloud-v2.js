'use strict';
(function () {
  const $ = (id) => document.getElementById(id);
  const api = window.api;
  if (!api) return;

  const fmtBytes = (b) => {
    if (!b) return '0 B';
    const u = ['B', 'KB', 'MB', 'GB', 'TB'];
    const i = Math.min(Math.floor(Math.log(b) / Math.log(1024)), u.length - 1);
    return (b / 1024 ** i).toFixed(i ? 1 : 0) + ' ' + u[i];
  };

  // Theme switcher persisted in localStorage (Ocean Light default / Deep Ocean Dark)
  const themeBtn = $('btThemeToggle');
  const applyTheme = (mode) => {
    document.documentElement.setAttribute('data-theme', mode);
    if (themeBtn) themeBtn.textContent = mode === 'dark' ? 'Light' : 'Dark';
    try { localStorage.setItem('nc_theme', mode); } catch {}
  };
  let savedTheme = 'light';
  try { savedTheme = localStorage.getItem('nc_theme') || 'light'; } catch {}
  applyTheme(savedTheme);
  if (themeBtn) {
    themeBtn.addEventListener('click', () => {
      const next = document.documentElement.getAttribute('data-theme') === 'dark' ? 'light' : 'dark';
      applyTheme(next);
    });
  }

  function makeRow(title, sub, actions) {
    const row = document.createElement('div');
    row.className = 'nc-row';
    const main = document.createElement('div');
    main.className = 'nc-row-main';
    const t = document.createElement('div');
    t.className = 'nc-row-title';
    t.textContent = title;
    const s = document.createElement('div');
    s.className = 'nc-row-sub';
    s.textContent = sub;
    main.appendChild(t);
    main.appendChild(s);
    row.appendChild(main);
    if (actions && actions.length) {
      const grp = document.createElement('div');
      grp.className = 'acoes';
      for (const a of actions) {
        const b = document.createElement('button');
        b.className = a.cls || 'sec';
        b.textContent = a.label;
        b.onclick = a.onClick;
        grp.appendChild(b);
      }
      row.appendChild(grp);
    }
    return row;
  }

  async function sharePrompt(filePath) {
    const recipient = window.prompt('Share to @username or +phone (Telegram):');
    if (!recipient) return;
    const strip = window.confirm('Strip NanoCloud metadata tags for a plain Telegram user?\nOK = Strip tags (Telegram user)\nCancel = Keep tags (NanoCloud user)');
    const r = await api.ncShareFile(filePath, recipient, strip);
    window.alert(r && r.ok ? 'Shared successfully!' : ('Share failed: ' + ((r && r.error) || 'unknown')));
  }

  async function loadFacesAndPhotos(query) {
    const chips = $('ncFacesChips');
    const list = $('ncPhotosList');
    if (!chips || !list) return;
    const fRes = await api.ncListFaces();
    chips.innerHTML = '';
    if (fRes && fRes.ok && fRes.data.length) {
      for (const f of fRes.data) {
        const btn = document.createElement('button');
        btn.className = 'nc-chip';
        btn.textContent = `${f.name} (${f.id} · ${f.count})`;
        btn.onclick = () => {
          const inp = $('ncPhotoSearch');
          if (inp) inp.value = f.id;
          loadFacesAndPhotos(f.id);
        };
        btn.oncontextmenu = async (ev) => {
          ev.preventDefault();
          const name = window.prompt(`Rename face ${f.id}:`, f.name);
          if (name) {
            await api.ncRenameFace(f.id, name);
            loadFacesAndPhotos($('ncPhotoSearch') ? $('ncPhotoSearch').value : '');
          }
        };
        chips.appendChild(btn);
      }
    }

    const pRes = await api.ncSearchPhotos(query || '');
    list.innerHTML = '';
    if (!pRes || !pRes.ok || !pRes.data.length) {
      list.innerHTML = '<p class="vazio">No matching photos or videos found.</p>';
      return;
    }
    for (const n of pRes.data.slice(0, 120)) {
      const faces = Array.isArray(n.faces) && n.faces.length ? ` | Faces: ${n.faces.join(', ')}` : '';
      list.appendChild(makeRow(
        n.path.split('/').pop() || n.path,
        `${fmtBytes(n.size)} | ${n.parts ? n.parts.length : 0} part(s)${faces}`,
        [
          { label: 'Share', onClick: () => sharePrompt(n.path) },
          { label: 'Trash', cls: 'perigo', onClick: async () => { await api.ncSoftDelete(n.path); loadFacesAndPhotos(query); } },
        ]
      ));
    }
  }

  async function loadAudio() {
    const list = $('ncAudioList');
    if (!list) return;
    const res = await api.ncListAudio();
    list.innerHTML = '';
    if (!res || !res.ok || !res.data.length) {
      list.innerHTML = '<p class="vazio">No audio files indexed yet.</p>';
      return;
    }
    for (const n of res.data) {
      list.appendChild(makeRow(
        n.path.split('/').pop() || n.path,
        `${fmtBytes(n.size)} | ${n.path}`,
        [
          { label: 'Share', onClick: () => sharePrompt(n.path) },
          { label: 'Trash', cls: 'perigo', onClick: async () => { await api.ncSoftDelete(n.path); loadAudio(); } },
        ]
      ));
    }
  }

  async function loadTrash() {
    const list = $('ncTrashList');
    if (!list) return;
    const res = await api.ncListTrash();
    list.innerHTML = '';
    if (!res || !res.ok || !res.data.length) {
      list.innerHTML = '<p class="vazio">Trash is empty.</p>';
      return;
    }
    for (const n of res.data) {
      list.appendChild(makeRow(
        n.path.split('/').pop() || n.path,
        `${n.path} | ${fmtBytes(n.size)}`,
        [
          { label: 'Restore', cls: 'prim', onClick: async () => { await api.ncRestoreTrash(n.recycleKey, false); loadTrash(); } },
          { label: 'Overwrite', onClick: async () => { await api.ncRestoreTrash(n.recycleKey, true); loadTrash(); } },
        ]
      ));
    }
  }

  async function loadPcFolders() {
    const list = $('ncPcFoldersList');
    if (!list || !api.ncListPcBackupFolders) return;
    const res = await api.ncListPcBackupFolders();
    const folders = (res && res.ok && Array.isArray(res.data)) ? res.data : [];
    list.innerHTML = '';
    if (!folders.length) {
      list.innerHTML = '<p class="vazio">No PC backup folders selected yet.</p>';
      return;
    }
    for (const dir of folders) {
      list.appendChild(makeRow(
        dir.split(/[\\/]/).pop() || dir,
        dir,
        [{
          label: 'Remove',
          cls: 'perigo',
          onClick: async () => { await api.ncRemovePcBackupFolder(dir); loadPcFolders(); },
        }]
      ));
    }
  }

  async function refreshCtxButton() {
    const btn = $('btNcCtxMenu');
    if (!btn || !api.ncContextMenuInstalled) return;
    const res = await api.ncContextMenuInstalled();
    const installed = !!(res && res.ok && res.data);
    btn.textContent = installed ? 'Remove Right-Click Menu' : 'Install Right-Click Menu';
    btn.dataset.installed = installed ? '1' : '0';
  }

  const bind = (id, fn) => { const el = $(id); if (el) el.addEventListener('click', fn); };
  bind('btNcPhotoSearch', () => loadFacesAndPhotos($('ncPhotoSearch') ? $('ncPhotoSearch').value : ''));
  bind('btNcRefreshFaces', async () => {
    if (api.ncSyncVault) await api.ncSyncVault();
    loadFacesAndPhotos($('ncPhotoSearch') ? $('ncPhotoSearch').value : '');
  });
  bind('btNcRefreshAudio', async () => {
    if (api.ncSyncVault) await api.ncSyncVault();
    loadAudio();
  });
  bind('btNcRefreshTrash', loadTrash);
  bind('btNcAddPcFolder', async () => { await api.ncAddPcBackupFolder(); loadPcFolders(); });
  bind('btNcRunPcBackup', async () => {
    const r = await api.ncRunPcBackupNow();
    if (r && r.ok) window.alert(`PC Backup finished: ${r.data.uploaded} uploaded, ${r.data.skipped} skipped.`);
    else window.alert('PC Backup error: ' + ((r && r.error) || 'unknown'));
  });
  bind('btNcUploadDrive', async () => {
    const r = await api.ncUploadToNanoDrive(null);
    if (r && r.ok && r.data) window.alert(`Uploaded to ${r.data.path}`);
    else if (r && !r.ok) window.alert('Upload error: ' + r.error);
  });
  bind('btNcSyncVault', async () => {
    const r = await api.ncSyncVault();
    if (r && r.ok) window.alert(`Synced ${r.data} mobile file(s) from Private Vault Channel.`);
  });
  bind('btNcCtxMenu', async () => {
    const btn = $('btNcCtxMenu');
    if (btn && btn.dataset.installed === '1') await api.ncRemoveContextMenu();
    else await api.ncInstallContextMenu();
    refreshCtxButton();
  });
  loadPcFolders();
  refreshCtxButton();

  document.querySelectorAll('.nav').forEach((btn) => {
    btn.addEventListener('click', () => {
      const t = btn.dataset.tela;
      if (t === 'photos') loadFacesAndPhotos($('ncPhotoSearch') ? $('ncPhotoSearch').value : '');
      if (t === 'audio') loadAudio();
      if (t === 'trash') loadTrash();
      requestAnimationFrame(moveNavLens);
    });
  });

  // ── Liquid Glass Sliding Bubble Lens (matches thecloud nav bubble) ──
  const glassNav = $('ncGlassNav');
  const navLens = $('ncNavLens');
  function moveNavLens() {
    if (!glassNav || !navLens) return;
    const active = glassNav.querySelector('.nav.ativo');
    if (!active) {
      navLens.classList.remove('visivel');
      return;
    }
    const navRect = glassNav.getBoundingClientRect();
    const btnRect = active.getBoundingClientRect();
    if (!btnRect.width) return;
    const x = btnRect.left - navRect.left + glassNav.scrollLeft;
    navLens.style.setProperty('width', `${btnRect.width}px`);
    navLens.style.setProperty('transform', `translate3d(${x}px, 0, 0)`);
    navLens.classList.add('visivel');
  }
  if (glassNav) {
    const observer = new MutationObserver(() => requestAnimationFrame(moveNavLens));
    glassNav.querySelectorAll('.nav').forEach((btn) => {
      observer.observe(btn, { attributes: true, attributeFilter: ['class'] });
    });
    glassNav.addEventListener('scroll', moveNavLens, { passive: true });
    window.addEventListener('resize', () => requestAnimationFrame(moveNavLens));
    setTimeout(moveNavLens, 60);
    setTimeout(moveNavLens, 280);
  }

  // ── Desktop Cursor-Tracked Specular Glass Sheen ──
  const GLASS_SEL = '.cartao, .disco, .numero, .nc-row';
  document.addEventListener('pointermove', (ev) => {
    const card = ev.target && ev.target.closest ? ev.target.closest(GLASS_SEL) : null;
    if (!card) return;
    const rect = card.getBoundingClientRect();
    card.style.setProperty('--mx', `${ev.clientX - rect.left}px`);
    card.style.setProperty('--my', `${ev.clientY - rect.top}px`);
  }, { passive: true });

  // ── thecloud Accent Color Switcher ──
  const accentPicker = $('ncAccentPicker');
  const applyAccent = (accent) => {
    const valid = ['blue', 'teal', 'indigo', 'purple', 'pink'];
    const chosen = valid.includes(accent) ? accent : 'blue';
    document.documentElement.setAttribute('data-accent', chosen);
    if (accentPicker) {
      accentPicker.querySelectorAll('.nc-accent-dot').forEach((dot) => {
        dot.classList.toggle('ativo', dot.dataset.accent === chosen);
      });
    }
    try { localStorage.setItem('nc_accent', chosen); } catch {}
  };
  let savedAccent = 'blue';
  try { savedAccent = localStorage.getItem('nc_accent') || 'blue'; } catch {}
  applyAccent(savedAccent);
  if (accentPicker) {
    accentPicker.querySelectorAll('.nc-accent-dot').forEach((dot) => {
      dot.addEventListener('click', () => applyAccent(dot.dataset.accent));
    });
  }
})();
