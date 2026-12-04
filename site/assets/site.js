// Download buttons: ask GitHub's public API for each repo's latest release.
// With a release, the button links straight to the right file and shows its
// version and size. Without one (or if the API is unreachable), the button keeps
// pointing at the repo's Releases page and a note offers the other ways in.
(function () {
  "use strict";

  var FALLBACK = {
    "DanielD2G/Clue": {
      none: 'No release published yet. Grab the APK from the latest <a href="https://github.com/DanielD2G/Clue/actions/workflows/build-apk.yml">Build APK run</a> (signed in to GitHub) or <a href="https://github.com/DanielD2G/Clue#build-from-source">build from source</a>.',
      error: 'Could not reach GitHub. See <a href="https://github.com/DanielD2G/Clue/releases">all releases</a>.'
    },
    "DanielD2G/ClueHost": {
      none: 'No installer published yet. <a href="https://github.com/DanielD2G/ClueHost#install-and-pair-with-clue">Build and install from source</a>.',
      error: 'Could not reach GitHub. See <a href="https://github.com/DanielD2G/ClueHost/releases">all releases</a>.'
    }
  };

  function pickAsset(assets, kind) {
    var named = function (re) {
      for (var i = 0; i < assets.length; i++) if (re.test(assets[i].name)) return assets[i];
      return null;
    };
    if (kind === "apk") {
      // build-apk.yml names them clue-<version>-standard.apk and clue-<version>-game.apk
      return named(/standard.*\.apk$/i) || named(/\.apk$/i);
    }
    return named(/(setup|install).*\.(exe|msi)$/i) || named(/\.(exe|msi)$/i) || named(/\.zip$/i);
  }

  function esc(s) {
    return String(s).replace(/[&<>"']/g, function (c) {
      return { "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c];
    });
  }

  function size(bytes) {
    return bytes >= 1048576 ? (bytes / 1048576).toFixed(1) + " MB" : Math.max(1, Math.round(bytes / 1024)) + " kB";
  }

  function load(repo) {
    var key = "clue-release:" + repo;
    try {
      var hit = JSON.parse(sessionStorage.getItem(key) || "null");
      if (hit && Date.now() - hit.t < 10 * 60 * 1000) return Promise.resolve(hit.v);
    } catch (e) { /* storage blocked: just fetch */ }

    return fetch("https://api.github.com/repos/" + repo + "/releases/latest", {
      headers: { Accept: "application/vnd.github+json" },
      referrerPolicy: "no-referrer"
    }).then(function (r) {
      if (r.status === 404) return { state: "none" };
      if (!r.ok) throw new Error("HTTP " + r.status);
      return r.json().then(function (j) {
        return { state: "ok", tag: j.tag_name, url: j.html_url, assets: (j.assets || []).map(function (a) {
          return { name: a.name, size: a.size, url: a.browser_download_url };
        }) };
      });
    }).then(function (v) {
      try { sessionStorage.setItem(key, JSON.stringify({ t: Date.now(), v: v })); } catch (e) { /* ignore */ }
      return v;
    });
  }

  function render(box, v) {
    var repo = box.getAttribute("data-release");
    var link = box.querySelector("[data-dl-link]");
    var meta = box.querySelector("[data-dl-meta]");
    var note = box.querySelector("[data-dl-note]");

    if (v.state === "ok") {
      var asset = pickAsset(v.assets, box.getAttribute("data-asset"));
      if (asset) {
        link.href = asset.url;
        meta.textContent = v.tag + " · " + size(asset.size);
        link.setAttribute("aria-label", link.querySelector(".btn__title").textContent + ", " + v.tag + ", " + asset.name + ", " + size(asset.size));
        note.innerHTML = esc(asset.name) + ' · <a href="' + esc(v.url) + '">Release notes</a>';
      } else {
        link.href = v.url;
        meta.textContent = v.tag + " · GitHub Releases";
        note.innerHTML = 'Pick the file for your device on the <a href="' + esc(v.url) + '">release page</a>.';
      }
    } else {
      meta.textContent = "See GitHub Releases";
      note.innerHTML = FALLBACK[repo][v.state === "none" ? "none" : "error"];
    }
    note.hidden = false;
  }

  var boxes = document.querySelectorAll("[data-release]");
  if (!window.fetch || !window.Promise) return;
  Array.prototype.forEach.call(boxes, function (box) {
    load(box.getAttribute("data-release"))
      .then(function (v) { render(box, v); })
      .catch(function () { render(box, { state: "error" }); });
  });
})();
