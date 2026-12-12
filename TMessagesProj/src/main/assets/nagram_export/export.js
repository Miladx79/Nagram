(function () {
  'use strict';
  var D = document, H = D.documentElement, W = window;
  var NG = W.NG || {}, S = NG.s || {};
  var KEY = 'nagram-export-theme';
  var qTheme = (/[?&]theme=([dl])/.exec(location.search) || [])[1] || '';
  function $(id) { return D.getElementById(id); }
  function on(el, ev, fn, opt) { if (el) el.addEventListener(ev, fn, opt || false); }

  // ---- theme: ?theme= from the in-app viewer, then the saved choice, then the system setting
  on($('thb'), 'click', function () {
    var d = !H.classList.contains('dark');
    H.classList.toggle('dark', d);
    qTheme = d ? 'd' : 'l';
    try { localStorage.setItem(KEY, qTheme); } catch (e) {}
  });
  // keep the theme while moving between pages of this export
  function withTheme(href) {
    if (!qTheme || !/^messages\d*\.html/.test(href)) return href;
    return href.replace(/^(messages\d*\.html)(\?[^#]*)?/, '$1?theme=' + qTheme);
  }

  // ---- sticky header height feeds the sticky day separators
  var hdr = D.querySelector('header');
  function measure() { H.style.setProperty('--hh', (hdr ? hdr.offsetHeight : 0) + 'px'); }
  measure();
  on(W, 'resize', measure);

  // ---- images that cannot load (opened through a viewer without folder access) keep their blurred preview
  D.addEventListener('error', function (e) {
    var t = e.target;
    if (t && t.tagName === 'IMG') t.classList.add('bad');
  }, true);

  // ---- search and filters: one pass over the rows of this page, only when the user asks
  var main = $('mn'), si = $('si'), sx = $('sx'), em = $('em'), flt = '', secs = null, timer = 0;
  function norm(s) {
    return (s || '').toLowerCase()
      .replace(/[\u064A\u0649]/g, '\u06CC').replace(/\u0643/g, '\u06A9').replace(/[\u0622\u0623\u0625]/g, '\u0627')
      .replace(/\u0629/g, '\u0647').replace(/\u06C0/g, '\u0647')
      .replace(/[\u064B-\u065F\u0670\u0640\u200C\u200D\u200E\u200F]/g, '')
      .replace(/[\u06F0-\u06F9]/g, function (c) { return String.fromCharCode(c.charCodeAt(0) - 0x06F0 + 48); })
      .replace(/[\u0660-\u0669]/g, function (c) { return String.fromCharCode(c.charCodeAt(0) - 0x0660 + 48); })
      .replace(/\s+/g, ' ');
  }
  function rowText(r) {
    if (r._t === undefined) r._t = norm(r.textContent);
    return r._t;
  }
  function apply() {
    if (!main) return;
    var q = norm(si ? si.value.trim() : ''), shown = 0;
    if (!secs) secs = main.getElementsByTagName('section');
    for (var i = 0; i < secs.length; i++) {
      var s = secs[i], vis = 0, c = s.children;
      for (var k = 0; k < c.length; k++) {
        var r = c[k];
        if (!r.classList.contains('r')) continue;
        var ok = (!flt || r.classList.contains(flt)) && (!q || rowText(r).indexOf(q) >= 0);
        if (ok === r.classList.contains('h')) r.classList.toggle('h', !ok);
        if (ok) vis++;
      }
      s.classList.toggle('h', !vis);
      shown += vis;
    }
    if (em) em.classList.toggle('h', shown > 0);
  }
  on($('chs'), 'click', function (e) {
    var c = e.target.closest('.ch');
    if (!c) return;
    var all = this.querySelectorAll('.ch');
    for (var i = 0; i < all.length; i++) all[i].classList.toggle('on', all[i] === c);
    flt = c.getAttribute('data-f') || '';
    apply();
    if (main) W.scrollTo(0, Math.min(W.scrollY, main.offsetTop - 80));
  });
  on($('sbt'), 'click', function () {
    if (!sx) return;
    var open = !sx.classList.contains('on');
    sx.classList.toggle('on', open);
    measure();
    if (open) si.focus();
    else if (si.value) { si.value = ''; apply(); closeGlobal(); }
  });
  on(si, 'input', function () { clearTimeout(timer); timer = setTimeout(apply, 220); });
  on(si, 'keydown', function (e) {
    if (e.key === 'Enter') { clearTimeout(timer); if (NG.n > 1) global(); else apply(); }
    if (e.key === 'Escape') { si.value = ''; apply(); closeGlobal(); }
  });
  function resetFilters() {
    if (!flt && !(si && si.value)) return;
    flt = '';
    if (si) si.value = '';
    var all = D.querySelectorAll('.ch');
    for (var i = 0; i < all.length; i++) all[i].classList.toggle('on', !all[i].getAttribute('data-f'));
    apply();
  }

  // ---- search across every page: loads the index file next to the pages on demand
  var idx = null, loading = false, gs = $('gs');
  function pageFile(p) { return p ? 'messages' + (p + 1) + '.html' : 'messages.html'; }
  function closeGlobal() { if (gs) gs.classList.add('h'); }
  function panel(head) {
    if (!gs) return null;
    gs.classList.remove('h');
    $('gst').textContent = head;
    var l = $('gsl');
    l.textContent = '';
    return l;
  }
  function global() {
    var q = norm(si.value.trim());
    if (!q || !NG.idx) return;
    if (idx) { results(q); return; }
    panel(S.searching || '…');
    if (loading) return;
    loading = true;
    var sc = D.createElement('script');
    sc.src = NG.idx;
    sc.onerror = function () { loading = false; panel(S.unavailable || ''); };
    D.head.appendChild(sc);
  }
  W.NG_INDEX = function (a) {
    for (var i = 0; i < a.length; i++) a[i][5] = norm(a[i][3] + ' ' + a[i][4]);
    idx = a;
    loading = false;
    results(norm(si.value.trim()));
  };
  function snippet(text, raw) {
    var frag = D.createDocumentFragment(), low = text.toLowerCase(), at = raw ? low.indexOf(raw.toLowerCase()) : -1;
    var from = Math.max(0, at - 60), part = text.substr(from, 220);
    if (from > 0) part = '…' + part;
    if (at < 0) { frag.appendChild(D.createTextNode(part)); return frag; }
    var rel = part.toLowerCase().indexOf(raw.toLowerCase());
    frag.appendChild(D.createTextNode(part.slice(0, rel)));
    var m = D.createElement('mark');
    m.textContent = part.substr(rel, raw.length);
    frag.appendChild(m);
    frag.appendChild(D.createTextNode(part.slice(rel + raw.length)));
    return frag;
  }
  function results(q) {
    if (!q) { closeGlobal(); return; }
    var hits = [], max = 400;
    for (var i = 0; i < idx.length && hits.length < max; i++) if (idx[i][5].indexOf(q) >= 0) hits.push(idx[i]);
    var head = hits.length ? (hits.length >= max ? (S.limited || '').replace('%1$s', max) : (S.count || '').replace('%1$s', hits.length)) : (S.none || '');
    var l = panel(head), raw = si.value.trim();
    if (!l) return;
    for (var k = 0; k < hits.length; k++) {
      var h = hits[k], a = D.createElement('a');
      a.className = 'gsr';
      a.href = withTheme(pageFile(h[1])) + '#m' + h[0];
      if (h[1] === NG.p) a.setAttribute('data-here', 'm' + h[0]);
      var meta = D.createElement('div'), n = D.createElement('b'), d = D.createElement('span'), t = D.createElement('div');
      meta.className = 'gm';
      t.className = 'gt';
      t.setAttribute('dir', 'auto');
      n.textContent = h[3];
      d.textContent = h[2];
      meta.appendChild(n);
      meta.appendChild(d);
      t.appendChild(snippet(h[4], raw));
      a.appendChild(meta);
      a.appendChild(t);
      l.appendChild(a);
    }
  }
  on($('sa'), 'click', global);
  on($('gsx'), 'click', closeGlobal);

  // ---- jumping to replied messages, with a button back to where the reader was
  var back = $('bk'), origin = null;
  function flash(el) {
    el.classList.remove('hl');
    void el.offsetWidth;
    el.classList.add('hl');
  }
  function jump(id, from) {
    var el = $(id);
    if (!el) return false;
    if (el.closest('.h')) resetFilters();
    var row = el.classList.contains('ph') ? el : (el.closest('.r') || el);
    row.scrollIntoView({ block: 'center' });
    flash(row);
    if (from) { origin = from; if (back) back.classList.remove('h'); }
    return true;
  }
  on(back, 'click', function () {
    if (origin) { origin.scrollIntoView({ block: 'center' }); flash(origin); }
    origin = null;
    back.classList.add('h');
  });

  // ---- photo viewer
  var lb = $('lb'), lbImg = lb ? lb.querySelector('img') : null, lbMsg = $('lm'), shots = [], shot = -1;
  function show(i) {
    if (i < 0 || i >= shots.length) return;
    shot = i;
    var a = shots[i];
    lbMsg.textContent = '';
    lbImg.classList.remove('bad');
    lbImg.onerror = function () {
      var thumb = a.querySelector('img');
      if (thumb && !thumb.classList.contains('bad') && lbImg.src !== thumb.src) { lbImg.src = thumb.src; }
      else { lbImg.classList.add('bad'); }
      lbMsg.textContent = S.original || '';
    };
    lbImg.src = a.getAttribute('href');
  }
  function openViewer(a) {
    var all = main.querySelectorAll('a.ph[data-p]');
    shots = [];
    for (var i = 0; i < all.length; i++) if (!all[i].closest('.h')) shots.push(all[i]);
    lb.classList.add('on');
    show(shots.indexOf(a));
  }
  function closeViewer() { lb.classList.remove('on'); lbImg.removeAttribute('src'); }
  if (lb) {
    on(lb, 'click', function (e) {
      if (e.target.closest('.lp')) show(shot - 1);
      else if (e.target.closest('.ln')) show(shot + 1);
      else if (e.target !== lbImg) closeViewer();
    });
    var tx = 0;
    on(lb, 'touchstart', function (e) { tx = e.touches[0].clientX; }, { passive: true });
    on(lb, 'touchend', function (e) {
      var dx = e.changedTouches[0].clientX - tx;
      if (Math.abs(dx) > 60) show(shot + (dx < 0 ? 1 : -1));
    }, { passive: true });
    on(D, 'keydown', function (e) {
      if (!lb.classList.contains('on')) return;
      if (e.key === 'Escape') closeViewer();
      if (e.key === 'ArrowLeft') show(shot - 1);
      if (e.key === 'ArrowRight') show(shot + 1);
    });
  }

  // ---- voice messages
  var playing = null;
  function bindAudio(vc, au) {
    if (au._b) return;
    au._b = 1;
    var wp = vc.querySelector('.wp'), vt = vc.querySelector('.vt'), total = vt ? vt.textContent : '';
    au.addEventListener('play', function () { vc.classList.add('on'); });
    au.addEventListener('pause', function () { vc.classList.remove('on'); });
    au.addEventListener('ended', function () {
      vc.classList.remove('on');
      if (wp) wp.style.setProperty('--p', '0%');
      if (vt) vt.textContent = total;
    });
    au.addEventListener('timeupdate', function () {
      var r = au.duration ? au.currentTime / au.duration : 0, s = Math.floor(au.currentTime);
      if (wp) wp.style.setProperty('--p', (r * 100).toFixed(1) + '%');
      if (vt) vt.textContent = Math.floor(s / 60) + ':' + ('0' + s % 60).slice(-2);
    });
  }
  function toggleAudio(vc, seek) {
    var au = vc.querySelector('audio');
    if (!au) return;
    bindAudio(vc, au);
    if (playing && playing !== au) playing.pause();
    if (seek !== undefined) {
      var go = function () { if (au.duration) au.currentTime = au.duration * seek; };
      if (au.readyState > 0) go(); else au.addEventListener('loadedmetadata', go, { once: true });
      if (au.paused) { au.play(); playing = au; }
      return;
    }
    if (au.paused) { au.play(); playing = au; } else au.pause();
  }

  // ---- one click handler for the whole page
  on(D, 'click', function (e) {
    var t = e.target, a;
    if ((a = t.closest('a.rp'))) {
      var href = a.getAttribute('href') || '';
      if (href.charAt(0) === '#') { e.preventDefault(); jump(href.slice(1), a.closest('.r')); }
      else a.setAttribute('href', withTheme(href));
      return;
    }
    if ((a = t.closest('a.gsr'))) {
      var here = a.getAttribute('data-here');
      if (here) { e.preventDefault(); closeGlobal(); jump(here, null); }
      return;
    }
    if ((a = t.closest('.ph.spm'))) { e.preventDefault(); a.classList.remove('spm'); return; }
    if ((a = t.closest('a.ph[data-p]')) && lb) { e.preventDefault(); openViewer(a); return; }
    if ((a = t.closest('a.gf, a.rnd'))) {
      e.preventDefault();
      var v = a.querySelector('video');
      if (!v) return;
      if (v.paused) { v.play(); a.classList.add('on'); } else { v.pause(); a.classList.remove('on'); }
      return;
    }
    if ((a = t.closest('.vc'))) {
      if (a.classList.contains('na')) return;
      var wv = t.closest('.wv');
      if (wv) { var b = wv.getBoundingClientRect(); toggleAudio(a, Math.min(1, Math.max(0, (e.clientX - b.left) / b.width))); }
      else if (t.closest('.pb')) toggleAudio(a);
      return;
    }
    if ((a = t.closest('.sp'))) { a.classList.add('o'); return; }
    if ((a = t.closest('blockquote.cq'))) { a.classList.toggle('op'); return; }
    if ((a = t.closest('.tx .ht'))) {
      if (sx) { sx.classList.add('on'); measure(); si.value = a.textContent; apply(); }
      return;
    }
    if ((a = t.closest('a[href]'))) {
      var h = a.getAttribute('href');
      if (/^messages\d*\.html/.test(h)) a.setAttribute('href', withTheme(h));
    }
  });
  var ps = $('ps');
  on(ps, 'change', function () { location.href = withTheme(ps.value); });

  // ---- gifs and video stickers play while they are on screen
  if ('IntersectionObserver' in W && main) {
    var auto = main.querySelectorAll('video.ap');
    if (auto.length) {
      var io = new IntersectionObserver(function (list) {
        for (var i = 0; i < list.length; i++) {
          var v = list[i].target;
          if (list[i].isIntersecting) { var p = v.play(); if (p && p.catch) p.catch(function () {}); }
          else v.pause();
        }
      }, { threshold: 0.4 });
      for (var i = 0; i < auto.length; i++) io.observe(auto[i]);
    }
  }

  // ---- back to top
  var up = $('up'), ticking = false;
  on(W, 'scroll', function () {
    if (ticking || !up) return;
    ticking = true;
    requestAnimationFrame(function () { up.classList.toggle('h', W.scrollY < W.innerHeight); ticking = false; });
  }, { passive: true });
  on(up, 'click', function () { W.scrollTo({ top: 0, behavior: 'smooth' }); });

  // ---- a link like messages3.html#m123 lands on the message, below the sticky header
  var hash = /^#(m\d+)$/.exec(location.hash);
  if (hash) setTimeout(function () { jump(hash[1], null); }, 60);
})();
