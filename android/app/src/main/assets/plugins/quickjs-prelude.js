/*
 * quickjs-prelude.js
 *
 * CommonJS + Node-builtin shims so a plugin backend (dist/backend.cjs) can run
 * inside the QuickJS host. It defines global `module`, `exports`, `require`,
 * `Buffer`, `TextEncoder` and `TextDecoder`.
 *
 * Host contract (provided by the parallel native slice, sandbox-relative paths):
 *   __lhFsRead(path)      -> string | null
 *   __lhFsWrite(path, s)  -> boolean
 *   __lhFsExists(path)    -> boolean
 *   __lhFsDelete(path)    -> boolean
 *   __lhSha256Hex(text)   -> string
 *   __lhRandomUUID()      -> string
 *
 * Shimmed node modules and members (exactly what session-notes/dist/backend.cjs
 * imports):
 *   node:crypto       createHash (sha256 only: update/digest("hex")), randomUUID
 *   node:fs           constants.O_RDONLY, O_NOFOLLOW, O_NONBLOCK (+ O_WRONLY,
 *                     O_RDWR, O_CREAT, O_EXCL, O_TRUNC, O_APPEND for callers)
 *   node:fs/promises  lstat, open, rename, rm
 *   node:path         join, basename, dirname, sep, delimiter
 *
 * Anything else is refused with an Error naming the module and member.
 *
 * Known limitations of the host contract:
 *   - lstat cannot tell a file from a directory: the host only reports whether a
 *     path exists, so an existing path reports isFile() true.
 *   - createHash works on UTF-8 text, because __lhSha256Hex takes text. Inputs
 *     that are not valid UTF-8 are rejected rather than hashed byte-for-byte.
 *   - rename is read + write + delete, not an atomic host rename.
 */
(function () {
  "use strict";

  var g = globalThis;

  function host(name) {
    var fn = g[name];
    if (typeof fn !== "function") {
      throw new Error("quickjs-prelude: host function " + name + " is not available");
    }
    return fn;
  }

  // ---- UTF-8 -------------------------------------------------------------

  function encodeUtf8(value) {
    var text = String(value);
    var out = [];
    for (var i = 0; i < text.length; i++) {
      var code = text.charCodeAt(i);
      if (code >= 0xd800 && code <= 0xdbff && i + 1 < text.length) {
        var next = text.charCodeAt(i + 1);
        if (next >= 0xdc00 && next <= 0xdfff) {
          code = 0x10000 + ((code - 0xd800) << 10) + (next - 0xdc00);
          i++;
        }
      }
      // Unpaired surrogates are not encodable; the WHATWG encoder substitutes.
      if (code >= 0xd800 && code <= 0xdfff) code = 0xfffd;
      if (code < 0x80) {
        out.push(code);
      } else if (code < 0x800) {
        out.push(0xc0 | (code >> 6), 0x80 | (code & 0x3f));
      } else if (code < 0x10000) {
        out.push(0xe0 | (code >> 12), 0x80 | ((code >> 6) & 0x3f), 0x80 | (code & 0x3f));
      } else {
        out.push(
          0xf0 | (code >> 18),
          0x80 | ((code >> 12) & 0x3f),
          0x80 | ((code >> 6) & 0x3f),
          0x80 | (code & 0x3f)
        );
      }
    }
    return new Uint8Array(out);
  }

  function decodeUtf8(bytes, options) {
    var fatal = !!(options && options.fatal);
    var ignoreBOM = !!(options && options.ignoreBOM);
    var input = bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes || []);
    var codePoints = [];
    var i = 0;

    function invalid(index) {
      if (fatal) {
        var error = new TypeError("The encoded data was not valid UTF-8");
        error.code = "ERR_ENCODING_INVALID_ENCODED_DATA";
        throw error;
      }
      codePoints.push(0xfffd);
      return index;
    }

    while (i < input.length) {
      var first = input[i];
      if (first < 0x80) {
        codePoints.push(first);
        i++;
        continue;
      }
      var needed;
      var code;
      var min;
      if (first >= 0xc2 && first <= 0xdf) {
        needed = 1; code = first & 0x1f; min = 0x80;
      } else if (first >= 0xe0 && first <= 0xef) {
        needed = 2; code = first & 0x0f; min = 0x800;
      } else if (first >= 0xf0 && first <= 0xf4) {
        needed = 3; code = first & 0x07; min = 0x10000;
      } else {
        i = invalid(i) + 1;
        continue;
      }
      var seen = 0;
      while (seen < needed) {
        var byte = input[i + seen + 1];
        if (byte === undefined || (byte & 0xc0) !== 0x80) break;
        code = (code << 6) | (byte & 0x3f);
        seen++;
      }
      if (seen < needed) {
        i = invalid(i) + 1;
        continue;
      }
      if (code < min || code > 0x10ffff || (code >= 0xd800 && code <= 0xdfff)) {
        i = invalid(i) + 1;
        continue;
      }
      codePoints.push(code);
      i += needed + 1;
    }

    var text = "";
    for (var p = 0; p < codePoints.length; p++) {
      var cp = codePoints[p];
      text += cp <= 0xffff ? String.fromCharCode(cp) : String.fromCodePoint(cp);
    }
    if (!ignoreBOM && text.charCodeAt(0) === 0xfeff) text = text.slice(1);
    return text;
  }

  function TextEncoderShim() {
    this.encoding = "utf-8";
  }
  TextEncoderShim.prototype.encode = function encode(value) {
    return encodeUtf8(value === undefined ? "" : value);
  };
  TextEncoderShim.prototype.encodeInto = function encodeInto() {
    throw new Error("quickjs-prelude: TextEncoder.encodeInto is not supported");
  };

  function TextDecoderShim(label, options) {
    var name = String(label === undefined ? "utf-8" : label).toLowerCase();
    if (name !== "utf-8" && name !== "utf8") {
      throw new RangeError("quickjs-prelude: TextDecoder only supports utf-8, not '" + label + "'");
    }
    this.encoding = "utf-8";
    this.fatal = !!(options && options.fatal);
    this.ignoreBOM = !!(options && options.ignoreBOM);
  }
  TextDecoderShim.prototype.decode = function decode(input) {
    if (input === undefined) return "";
    return decodeUtf8(input, { fatal: this.fatal, ignoreBOM: this.ignoreBOM });
  };

  // ---- Buffer ------------------------------------------------------------

  class BufferShim extends Uint8Array {
    static from(value, encoding) {
      if (typeof value === "string") {
        var enc = String(encoding === undefined ? "utf8" : encoding).toLowerCase();
        if (enc !== "utf8" && enc !== "utf-8") {
          throw new Error("quickjs-prelude: Buffer.from encoding '" + encoding + "' is not supported (only utf8)");
        }
        return new BufferShim(encodeUtf8(value));
      }
      if (value instanceof Uint8Array || Array.isArray(value) || value instanceof ArrayBuffer) {
        return new BufferShim(value);
      }
      throw new Error("quickjs-prelude: Buffer.from only supports strings, byte arrays and ArrayBuffers");
    }

    static isBuffer(value) {
      return value instanceof BufferShim;
    }

    toString(encoding, start, end) {
      if (encoding !== undefined && !/^utf-?8$/i.test(String(encoding))) {
        throw new Error("quickjs-prelude: Buffer#toString encoding '" + encoding + "' is not supported (only utf8)");
      }
      return decodeUtf8(this.subarray(start || 0, end === undefined ? this.length : end), {
        fatal: false,
        ignoreBOM: true,
      });
    }
  }

  // ---- unsupported-member guard -----------------------------------------

  // Unknown members throw an explicit error instead of silently returning
  // undefined. `__esModule`, `then` and symbols stay undefined so CommonJS
  // interop and promise checks keep working.
  function makeModule(name, members) {
    var allowed = { __esModule: true, then: true, toJSON: true };
    return new Proxy(members, {
      get: function (target, property, receiver) {
        if (typeof property === "symbol") return Reflect.get(target, property, receiver);
        if (Object.prototype.hasOwnProperty.call(target, property)) {
          return Reflect.get(target, property, receiver);
        }
        if (allowed[property] === true) return undefined;
        if (property in target) return Reflect.get(target, property, receiver);
        throw new Error("quickjs-prelude: " + name + "." + String(property) + " is not supported");
      },
    });
  }

  // ---- node:path (minimal POSIX) -----------------------------------------

  function normalizePath(joined) {
    var absolute = joined.charAt(0) === "/";
    var segments = [];
    var parts = joined.split("/");
    for (var i = 0; i < parts.length; i++) {
      var part = parts[i];
      if (part === "" || part === ".") continue;
      if (part === "..") {
        if (segments.length > 0 && segments[segments.length - 1] !== "..") segments.pop();
        else if (!absolute) segments.push("..");
      } else {
        segments.push(part);
      }
    }
    var body = segments.join("/");
    if (absolute) return "/" + body;
    return body === "" ? "." : body;
  }

  function joinPath() {
    var present = [];
    for (var i = 0; i < arguments.length; i++) {
      var part = arguments[i];
      if (typeof part !== "string") throw new TypeError("quickjs-prelude: path.join expects string arguments");
      if (part !== "") present.push(part);
    }
    if (present.length === 0) return ".";
    return normalizePath(present.join("/"));
  }

  function basenamePath(target, suffix) {
    var value = String(target);
    var end = value.length;
    while (end > 0 && value.charAt(end - 1) === "/") end--;
    if (end === 0) return "";
    var start = value.lastIndexOf("/", end - 1) + 1;
    var base = value.slice(start, end);
    var tail = suffix === undefined ? "" : String(suffix);
    if (tail !== "" && base !== tail && base.slice(-tail.length) === tail) {
      base = base.slice(0, base.length - tail.length);
    }
    return base;
  }

  function dirnamePath(target) {
    var value = String(target);
    if (value === "") return ".";
    var end = value.length;
    while (end > 0 && value.charAt(end - 1) === "/") end--;
    if (end === 0) return "/";
    var index = value.lastIndexOf("/", end - 1);
    if (index === -1) return ".";
    var rootEnd = index;
    while (rootEnd > 0 && value.charAt(rootEnd - 1) === "/") rootEnd--;
    if (rootEnd === 0) return "/";
    return value.slice(0, rootEnd);
  }

  var pathShim = makeModule("node:path", {
    join: joinPath,
    basename: basenamePath,
    dirname: dirnamePath,
    sep: "/",
    delimiter: ":",
  });

  // ---- node:crypto -------------------------------------------------------

  var cryptoShim = makeModule("node:crypto", {
    createHash: function createHash(algorithm) {
      if (String(algorithm).toLowerCase() !== "sha256") {
        throw new Error("quickjs-prelude: node:crypto.createHash('" + algorithm + "') is not supported; only sha256");
      }
      var text = "";
      var finished = false;
      var hash = {
        update: function update(chunk, encoding) {
          if (finished) throw new Error("quickjs-prelude: createHash().update() after digest()");
          if (typeof chunk === "string") {
            if (encoding !== undefined && !/^utf-?8$/i.test(String(encoding))) {
              throw new Error("quickjs-prelude: createHash().update encoding '" + encoding + "' is not supported (only utf8)");
            }
            text += chunk;
          } else if (chunk instanceof Uint8Array) {
            text += decodeUtf8(chunk, { fatal: true, ignoreBOM: true });
          } else {
            throw new Error("quickjs-prelude: createHash().update() expects a string or bytes");
          }
          return hash;
        },
        digest: function digest(encoding) {
          if (finished) throw new Error("quickjs-prelude: createHash().digest() called twice");
          finished = true;
          var hex = host("__lhSha256Hex")(text);
          if (encoding === undefined || String(encoding).toLowerCase() === "hex") return hex;
          throw new Error("quickjs-prelude: createHash().digest('" + encoding + "') is not supported; only hex");
        },
      };
      return hash;
    },
    randomUUID: function randomUUID() {
      return host("__lhRandomUUID")();
    },
  });

  // ---- node:fs -----------------------------------------------------------

  var fsShim = makeModule("node:fs", {
    constants: {
      O_RDONLY: 0,
      O_WRONLY: 1,
      O_RDWR: 2,
      O_CREAT: 0o100,
      O_EXCL: 0o200,
      O_TRUNC: 0o1000,
      O_APPEND: 0o2000,
      O_NONBLOCK: 0o4000,
      O_NOFOLLOW: 0o400000,
    },
  });

  // ---- node:fs/promises --------------------------------------------------

  function fsError(code, syscall, target) {
    var error = new Error(code + ": " + syscall + " '" + target + "'");
    error.code = code;
    error.syscall = syscall;
    error.path = target;
    return error;
  }

  function statStub(target) {
    return {
      isFile: function isFile() {
        return host("__lhFsExists")(target);
      },
      isDirectory: function isDirectory() {
        // The host only reports existence, so a directory cannot be told apart.
        return false;
      },
    };
  }

  function openHandle(target, flags) {
    var numeric = typeof flags === "number";
    var write = false;
    var exclusive = false;

    if (numeric) {
      if ((flags & 3) !== 0) {
        throw new Error("quickjs-prelude: node:fs/promises.open only supports read-only numeric flags");
      }
    } else {
      var text = String(flags);
      if (text.indexOf("+") !== -1) {
        throw new Error("quickjs-prelude: node:fs/promises.open flags '" + text + "' are not supported");
      }
      if (!/^[rwa]/.test(text)) {
        throw new Error("quickjs-prelude: node:fs/promises.open flags '" + text + "' are not supported");
      }
      write = text.charAt(0) !== "r";
      exclusive = text.indexOf("x") !== -1;
    }

    if (!write && !host("__lhFsExists")(target)) throw fsError("ENOENT", "open", target);
    if (exclusive && host("__lhFsExists")(target)) throw fsError("EEXIST", "open", target);

    var closed = false;
    function ensureOpen() {
      if (closed) throw fsError("EBADF", "file", target);
    }

    return {
      stat: async function stat() {
        ensureOpen();
        if (!host("__lhFsExists")(target)) throw fsError("ENOENT", "stat", target);
        return statStub(target);
      },
      readFile: async function readFile() {
        ensureOpen();
        var content = host("__lhFsRead")(target);
        if (content === null) throw fsError("ENOENT", "read", target);
        return BufferShim.from(content, "utf8");
      },
      writeFile: async function writeFile(data) {
        ensureOpen();
        if (!write) throw fsError("EBADF", "write", target);
        var text;
        if (typeof data === "string") {
          text = data;
        } else if (data instanceof Uint8Array) {
          text = decodeUtf8(data, { fatal: true, ignoreBOM: true });
        } else {
          throw new Error("quickjs-prelude: filehandle.writeFile expects a string or bytes");
        }
        if (!host("__lhFsWrite")(target, text)) throw fsError("EIO", "write", target);
      },
      close: async function close() {
        closed = true;
      },
    };
  }

  var promisesShim = makeModule("node:fs/promises", {
    lstat: async function lstat(target) {
      if (!host("__lhFsExists")(target)) throw fsError("ENOENT", "lstat", target);
      return statStub(target);
    },
    open: async function open(target, flags) {
      return openHandle(target, flags);
    },
    rename: async function rename(from, to) {
      var content = host("__lhFsRead")(from);
      if (content === null) throw fsError("ENOENT", "rename", from);
      if (!host("__lhFsWrite")(to, content)) throw fsError("EIO", "rename", to);
      if (!host("__lhFsDelete")(from)) throw fsError("EIO", "rename", from);
    },
    rm: async function rm(target, options) {
      var force = !!(options && options.force);
      if (!host("__lhFsExists")(target)) {
        if (force) return;
        throw fsError("ENOENT", "rm", target);
      }
      if (!host("__lhFsDelete")(target)) throw fsError("EIO", "rm", target);
    },
  });

  // ---- CommonJS globals --------------------------------------------------

  var modules = Object.create(null);
  modules["node:crypto"] = cryptoShim;
  modules["node:fs"] = fsShim;
  modules["node:fs/promises"] = promisesShim;
  modules["node:path"] = pathShim;

  g.module = { exports: {} };
  g.exports = g.module.exports;
  g.require = function require(id) {
    var key = String(id);
    if (Object.prototype.hasOwnProperty.call(modules, key)) return modules[key];
    throw new Error("quickjs-prelude: module '" + key + "' is not available");
  };
  g.Buffer = BufferShim;
  g.TextEncoder = TextEncoderShim;
  g.TextDecoder = TextDecoderShim;
})();
