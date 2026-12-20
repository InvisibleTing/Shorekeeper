/*
 * Shorekeeper — entorno para ejecutar plugins de LNReader (formato compatible).
 * Las peticiones de red pasan por Kotlin (OkHttp), así no hay bloqueos CORS.
 * "SKLibs" lo genera esbuild al compilar (cheerio, htmlparser2, dayjs, @noble/ciphers).
 */
(function () {
  'use strict';
  var B = window.SKBridge;
  var libs = window.SKLibs || null;
  var pending = {};
  var seq = 0;
  var plugins = {};

  function b64ToBytes(b64) {
    var bin = atob(b64 || '');
    var out = new Uint8Array(bin.length);
    for (var i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
    return out;
  }
  function bytesToB64(bytes) {
    var s = '';
    for (var i = 0; i < bytes.length; i += 0x8000) s += String.fromCharCode.apply(null, bytes.subarray(i, i + 0x8000));
    return btoa(s);
  }
  function utf8(str) { return new TextEncoder().encode(str); }

  function headersToObject(h) {
    var o = {};
    if (!h) return o;
    if (typeof Headers !== 'undefined' && h instanceof Headers) { h.forEach(function (v, k) { o[k] = v; }); return o; }
    if (Array.isArray(h)) { h.forEach(function (p) { o[p[0]] = p[1]; }); return o; }
    Object.keys(h).forEach(function (k) { o[k] = String(h[k]); });
    return o;
  }

  /** Convierte el cuerpo de la petición en bytes + tipo de contenido. */
  function encodeBody(body, headers) {
    if (body == null) return null;
    if (typeof body === 'string') return utf8(body);
    if (typeof URLSearchParams !== 'undefined' && body instanceof URLSearchParams) {
      if (!hasHeader(headers, 'content-type')) headers['Content-Type'] = 'application/x-www-form-urlencoded;charset=UTF-8';
      return utf8(body.toString());
    }
    if (typeof FormData !== 'undefined' && body instanceof FormData) {
      var boundary = '----SKBoundary' + Math.random().toString(16).slice(2);
      var parts = '';
      body.forEach(function (v, k) {
        parts += '--' + boundary + '\r\nContent-Disposition: form-data; name="' + k + '"\r\n\r\n' + String(v) + '\r\n';
      });
      parts += '--' + boundary + '--\r\n';
      headers['Content-Type'] = 'multipart/form-data; boundary=' + boundary;
      return utf8(parts);
    }
    if (body instanceof ArrayBuffer) return new Uint8Array(body);
    if (ArrayBuffer.isView(body)) return new Uint8Array(body.buffer, body.byteOffset, body.byteLength);
    return utf8(JSON.stringify(body));
  }
  function hasHeader(h, name) {
    return Object.keys(h).some(function (k) { return k.toLowerCase() === name; });
  }

  /** fetch que usa la red de la app. Devuelve un Response estándar. */
  function nativeFetch(url, init) {
    init = init || {};
    var headers = headersToObject(init.headers);
    if (!hasHeader(headers, 'user-agent')) headers['User-Agent'] = B.userAgent();
    var bodyBytes = encodeBody(init.body, headers);
    var id = 'f' + (++seq);
    return new Promise(function (resolve, reject) {
      pending[id] = { resolve: resolve, reject: reject };
      B.fetch(id, String(url), (init.method || 'GET').toUpperCase(), JSON.stringify(headers),
        bodyBytes ? bytesToB64(bodyBytes) : '');
    });
  }

  window.SK_fetchDone = function (id, status, finalUrl, headersJson, bodyB64) {
    var p = pending[id]; delete pending[id];
    if (!p) return;
    try {
      var nullBody = [101, 204, 205, 304].indexOf(status) >= 0;
      var resp = new Response(nullBody ? null : b64ToBytes(bodyB64), {
        status: status < 200 || status > 599 ? 200 : status,
        headers: JSON.parse(headersJson || '{}'),
      });
      Object.defineProperty(resp, 'url', { value: finalUrl });
      Object.defineProperty(resp, 'redirected', { value: false });
      p.resolve(resp);
    } catch (e) { p.reject(e); }
  };
  window.SK_fetchFail = function (id, message) {
    var p = pending[id]; delete pending[id];
    if (p) p.reject(new TypeError('Network request failed: ' + message));
  };

  // Los plugins a veces usan fetch directamente.
  window.fetch = nativeFetch;

  var fetchLib = {
    fetchApi: nativeFetch,
    fetchText: function (url, init, encoding) {
      return nativeFetch(url, init).then(function (r) {
        if (!r.ok) throw new Error('HTTP ' + r.status);
        return r.arrayBuffer();
      }).then(function (buf) { return new TextDecoder(encoding || 'utf-8').decode(buf); });
    },
    fetchProto: function () { return Promise.reject(new Error('fetchProto no está disponible en Shorekeeper')); },
    fetchViaWebview: function (url, options) {
      return nativeFetch(url, options || {}).then(function (r) { return r.text(); });
    },
  };

  var NovelStatus = {
    Unknown: 'Unknown', Ongoing: 'Ongoing', Completed: 'Completed', Licensed: 'Licensed',
    PublishingFinished: 'Publishing Finished', Cancelled: 'Cancelled', OnHiatus: 'On Hiatus', STUB: 'STUB', Inactive: 'Inactive',
  };
  var FilterTypes = {
    TextInput: 'Text', Picker: 'Picker', CheckboxGroup: 'Checkbox', Switch: 'Switch',
    ExcludableCheckboxGroup: 'XCheckbox', MultiText: 'MultiText',
  };
  var PluginErrorCodes = {
    Captcha: 'Captcha error, please open in webview',
    Cloudflare: 'Cloudflare is blocking requests. Try again later.',
    RateLimited: 'Too many requests (429). Please try again later.',
    NotFound: 'Content not found (404), it may have been removed from this source.',
    NovelNotFound: 'Novel not found (404), it may have been removed from this source.',
    ChapterNotFound: 'Chapter not found (404), it may have been removed from this source.',
    AuthRequired: 'Authentication required. Please log in via WebView.',
    EmptyContent: 'No readable content was found.',
    InvalidResponse: 'Invalid response from source.',
    NetworkError: 'Could not reach site, please try to open in webview.',
  };
  function createPluginError(code, opts) {
    var e = new Error((opts && opts.message) || code); e.name = 'PluginError'; e.code = code;
    if (opts && opts.status !== undefined) e.status = opts.status;
    if (opts && opts.url) e.url = opts.url;
    return e;
  }
  function httpError(status, message, url) {
    var map = { 401: PluginErrorCodes.AuthRequired, 403: PluginErrorCodes.Cloudflare, 404: PluginErrorCodes.NotFound,
      429: PluginErrorCodes.RateLimited, 503: PluginErrorCodes.Cloudflare };
    return createPluginError(map[status] || PluginErrorCodes.InvalidResponse, { status: status, message: message || ('HTTP ' + status), url: url });
  }
  var CHALLENGES = ['bot verification', 'just a moment...', 'attention required! | cloudflare', 'one moment...', 'un instant...', 'redirecting...'];
  function isChallengeHtml(html) {
    var m = /<title>([^<]*)<\/title>/i.exec(html || '');
    var t = m ? m[1].trim().toLowerCase() : '';
    return CHALLENGES.indexOf(t) >= 0 || /cf-browser-verification|challenge-platform/.test(html || '');
  }
  var pluginErrorLib = {
    PluginError: PluginErrorCodes,
    createPluginError: createPluginError,
    httpError: httpError,
    checkResponse: function (res, opts) {
      if (!res.ok) throw httpError(res.status, opts && opts.message, res.url);
      return res;
    },
    isChallengeHtml: isChallengeHtml,
    assertNoChallenge: function (html, url) {
      if (isChallengeHtml(html)) throw createPluginError(PluginErrorCodes.Cloudflare, { url: url });
      return html;
    },
    isPluginError: function (e) { return !!(e && e.name === 'PluginError'); },
  };

  function isUrlAbsolute(url) {
    if (!url) return false;
    if (url.indexOf('//') === 0) return true;
    if (url.indexOf('://') === -1 || url.indexOf('.') === -1 || url.indexOf('/') === -1) return false;
    if (url.indexOf(':') > url.indexOf('/')) return false;
    return url.indexOf('://') < url.indexOf('.');
  }

  function makeStorage(pluginId) {
    function k(key) { return pluginId + '_DB_' + key; }
    var storage = {
      set: function (key, value, expires) {
        var item = { created: new Date(), value: value, expires: expires instanceof Date ? expires.getTime() : expires };
        B.storageSet(k(key), JSON.stringify(item));
      },
      get: function (key, raw) {
        var s = B.storageGet(k(key));
        if (!s) return undefined;
        try {
          var item = JSON.parse(s);
          if (item.expires && Date.now() > item.expires) { B.storageDelete(k(key)); return undefined; }
          return raw ? item : item.value;
        } catch (e) { return undefined; }
      },
      delete: function (key) { B.storageDelete(k(key)); },
      getAllKeys: function () {
        var all = JSON.parse(B.storageKeys(pluginId + '_DB_') || '[]');
        return all.map(function (x) { return x.substring((pluginId + '_DB_').length); });
      },
      clearAll: function () { storage.getAllKeys().forEach(function (x) { storage.delete(x); }); },
    };
    return {
      storage: storage,
      localStorage: { get: function () { try { return JSON.parse(B.storageGet(pluginId + '_LocalStorage') || 'null') || undefined; } catch (e) { return undefined; } } },
      sessionStorage: { get: function () { try { return JSON.parse(B.storageGet(pluginId + '_SessionStorage') || 'null') || undefined; } catch (e) { return undefined; } } },
    };
  }

  function urlencodeLib() {
    return {
      encode: function (s) { return encodeURIComponent(s); },
      decode: function (s) { return decodeURIComponent(String(s).replace(/\+/g, ' ')); },
    };
  }

  function requireFor(pluginId) {
    return function (name) {
      switch (name) {
        case 'cheerio': return { load: libs.load };
        case 'htmlparser2': return { Parser: libs.Parser };
        case 'dayjs': return libs.dayjs;
        case 'urlencode': return urlencodeLib();
        case '@libs/fetch': return fetchLib;
        case '@libs/novelStatus': return { NovelStatus: NovelStatus };
        case '@libs/filterInputs': return { FilterTypes: FilterTypes };
        case '@libs/defaultCover': return { defaultCover: 'https://github.com/lnreader/lnreader-plugins/blob/master/public/static/coverNotAvailable.webp?raw=true' };
        case '@libs/isAbsoluteUrl': return { isUrlAbsolute: isUrlAbsolute };
        case '@libs/storage': return makeStorage(pluginId);
        case '@libs/pluginError': return pluginErrorLib;
        case '@libs/aes': return { gcm: libs.gcm };
        case '@libs/utils': return { utf8ToBytes: libs.utf8ToBytes, bytesToUtf8: libs.bytesToUtf8 };
        default: throw new Error('Módulo no disponible: ' + name);
      }
    };
  }

  function load(pluginId) {
    if (plugins[pluginId]) return plugins[pluginId];
    if (!libs) throw new Error('El motor de plugins no se incluyó en esta versión');
    var code = B.pluginCode(pluginId);
    if (!code) throw new Error('Plugin no instalado: ' + pluginId);
    var module = {};
    var plugin = Function('require', 'module', 'const exports = module.exports = {};\n' + code + '\n;return exports.default')(requireFor(pluginId), module);
    if (!plugin) throw new Error('El plugin no exporta nada');
    plugins[pluginId] = plugin;
    return plugin;
  }

  function defaultFilters(plugin) {
    var out = {};
    var f = plugin.filters || {};
    Object.keys(f).forEach(function (key) { out[key] = { type: f[key].type, value: f[key].value }; });
    return out;
  }

  /** Punto de entrada desde Kotlin. */
  window.SK_call = function (callId, pluginId, method, argsJson) {
    Promise.resolve().then(function () {
      var plugin = load(pluginId);
      var args = JSON.parse(argsJson || '[]');
      switch (method) {
        case 'info':
          return { id: plugin.id, name: plugin.name, site: plugin.site, version: plugin.version, lang: plugin.lang,
            hasSearch: typeof plugin.searchNovels === 'function', hasPage: typeof plugin.parsePage === 'function' };
        case 'popularNovels':
          return plugin.popularNovels(args[0], { showLatestNovels: !!args[1], filters: defaultFilters(plugin) });
        case 'searchNovels':
          return plugin.searchNovels(args[0], args[1]);
        case 'parseNovel':
          return plugin.parseNovel(args[0]);
        case 'parsePage':
          return plugin.parsePage(args[0], String(args[1]));
        case 'parseChapter':
          return plugin.parseChapter(args[0]);
        case 'resolveUrl':
          return typeof plugin.resolveUrl === 'function' ? plugin.resolveUrl(args[0], !!args[1]) : null;
        default:
          throw new Error('Método desconocido: ' + method);
      }
    }).then(function (value) {
      B.result(callId, JSON.stringify({ ok: true, value: value === undefined ? null : value }));
    }, function (err) {
      B.result(callId, JSON.stringify({ ok: false, error: String((err && err.message) || err), stack: String((err && err.stack) || '') }));
    });
  };

  window.SK_reset = function (pluginId) { if (pluginId) delete plugins[pluginId]; else plugins = {}; };
  B.ready(libs ? 'ok' : 'nolibs');
})();
