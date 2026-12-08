// Pons Cast: meldet <video>-Elemente der Seite an den Sender (docs/sender.md, Videoerkennung).
// Läuft in jedem Rahmen (auch eingebettete Player). Meldungen gehen über die Brücke
// window.PonsCastBridge.report(json); der Sender prüft alles, was hier ankommt.
(function () {
  'use strict';
  if (window.__ponsCast) return;
  var bridge = window.PonsCastBridge;
  var MAX = 16000;

  function report(video) {
    try {
      if (!bridge || !video) return;
      var sources = [];
      var list = video.getElementsByTagName('source');
      for (var i = 0; i < list.length && i < 8; i++) {
        sources.push({ src: String(list[i].src || ''), type: String(list[i].type || '') });
      }
      var data = {
        currentSrc: String(video.currentSrc || ''),
        src: String(video.src || ''),
        sources: sources,
        time: isFinite(video.currentTime) ? video.currentTime : 0,
        frame: String(location.href || '').slice(0, 4096)
      };
      var json = JSON.stringify(data);
      if (json.length <= MAX) bridge.report(json);
    } catch (e) { /* Seite darf den Sender nicht stören */ }
  }

  function hook(video) {
    if (!video || video.__ponsCastHooked) return;
    video.__ponsCastHooked = true;
    var events = ['loadedmetadata', 'play', 'playing', 'pause', 'seeked', 'emptied'];
    for (var i = 0; i < events.length; i++) {
      video.addEventListener(events[i], function () { report(video); }, true);
    }
    var last = 0;
    video.addEventListener('timeupdate', function () {
      var now = Date.now();
      if (now - last > 2000) { last = now; report(video); }
    }, true);
    report(video);
  }

  function scan(root) {
    var videos = (root || document).getElementsByTagName ? (root || document).getElementsByTagName('video') : [];
    for (var i = 0; i < videos.length; i++) hook(videos[i]);
  }

  function onMutations(mutations) {
    for (var i = 0; i < mutations.length; i++) {
      var m = mutations[i];
      if (m.type === 'attributes') {
        var t = m.target;
        if (t.tagName === 'VIDEO') report(t);
        else if (t.tagName === 'SOURCE' && t.parentNode && t.parentNode.tagName === 'VIDEO') report(t.parentNode);
        continue;
      }
      for (var j = 0; j < m.addedNodes.length; j++) {
        var n = m.addedNodes[j];
        if (n.nodeType !== 1) continue;
        if (n.tagName === 'VIDEO') hook(n);
        else if (n.tagName === 'SOURCE' && n.parentNode && n.parentNode.tagName === 'VIDEO') report(n.parentNode);
        else scan(n);
      }
    }
  }

  function pauseAll() {
    var videos = document.getElementsByTagName('video');
    for (var i = 0; i < videos.length; i++) {
      try { videos[i].pause(); } catch (e) { /* weiter */ }
    }
    for (var k = 0; k < window.frames.length; k++) {
      try { window.frames[k].postMessage({ __ponsCast: 'pause' }, '*'); } catch (e) { /* weiter */ }
    }
  }

  window.addEventListener('message', function (event) {
    if (event && event.data && event.data.__ponsCast === 'pause') pauseAll();
  });

  try {
    new MutationObserver(onMutations).observe(document.documentElement || document, {
      childList: true, subtree: true, attributes: true, attributeFilter: ['src']
    });
  } catch (e) { /* ohne Beobachter bleibt der erste Durchlauf */ }

  Object.defineProperty(window, '__ponsCast', { value: { pauseAll: pauseAll, scan: scan }, configurable: false });
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', function () { scan(); });
  else scan();
})();
