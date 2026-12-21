/*
 * quickjs-loader.js
 *
 * Evaluates a plugin backend (CommonJS) on top of quickjs-prelude.js and
 * exposes the host entry points:
 *
 *   __lhHandleBackend(operation, inputJson) -> Promise<JSON string>
 *   __lhDisposeBackend()                    -> Promise<void>
 *
 * Globals the host sets before evaluating this file:
 *   __lhBackendSource   the backend.cjs source as a string
 *   __lhBackendContext  {
 *                          dataDirectory: string,     sandbox-relative
 *                          sessions: Array<{ id, kind? }>,
 *                          signal?: { aborted: boolean }
 *                        }
 *
 * __lhHandleBackend resolves to the handler's result as JSON, or to
 * {"error":"..."} when the operation is unknown or the handler throws/rejects.
 * The session-notes backend exports activate(context); a direct handle(context)
 * export is accepted as a fallback.
 */
(function () {
  "use strict";

  var g = globalThis;

  function fail(message) {
    throw new Error("quickjs-loader: " + message);
  }

  if (typeof g.require !== "function" || !g.module || typeof g.module !== "object") {
    fail("quickjs-prelude.js must be evaluated first (module/require are missing)");
  }
  if (typeof g.__lhBackendSource !== "string") fail("__lhBackendSource (string) is not set");

  var context = g.__lhBackendContext;
  if (!context || typeof context !== "object") fail("__lhBackendContext (object) is not set");
  if (typeof context.dataDirectory !== "string") fail("__lhBackendContext.dataDirectory (string) is not set");

  var sessions = Array.isArray(context.sessions) ? context.sessions : [];
  var signal = context.signal && typeof context.signal === "object" ? context.signal : { aborted: false };
  var handlers = new Map();

  // Indirect eval runs the CommonJS source in global scope, where the prelude
  // installed module/exports/require.
  (0, eval)(g.__lhBackendSource);

  var exported = g.module.exports;
  var activate = null;
  if (exported && typeof exported.activate === "function") activate = exported.activate;
  else if (exported && typeof exported.handle === "function") activate = exported.handle;
  if (activate === null) fail("backend did not export activate(context)");

  var backendContext = {
    dataDirectory: context.dataDirectory,
    signal: signal,
    handle: function handle(name, handler) {
      if (typeof name !== "string" || typeof handler !== "function") {
        fail("handle(name, handler) expects a string and a function");
      }
      if (handlers.has(name)) fail("duplicate backend operation '" + name + "'");
      handlers.set(name, handler);
      return function unregister() {
        if (handlers.get(name) === handler) handlers.delete(name);
      };
    },
    learning: {
      getSession: function getSession(id) {
        for (var i = 0; i < sessions.length; i++) {
          var session = sessions[i];
          if (session && session.id === id) {
            return { id: session.id, kind: session.kind, title: session.title };
          }
        }
        return null;
      },
    },
  };

  var cleanup = null;
  var activation = Promise.resolve(activate(backendContext)).then(function (value) {
    cleanup = typeof value === "function" ? value : null;
  });

  function errorJson(error) {
    var message = error && typeof error.message === "string" ? error.message : String(error);
    return JSON.stringify({ error: message });
  }

  g.__lhHandleBackend = function __lhHandleBackend(operation, inputJson) {
    return activation.then(
      function () {
        return new Promise(function (resolve) {
          try {
            var handler = handlers.get(operation);
            if (typeof handler !== "function") {
              throw new Error("Unknown backend operation '" + String(operation) + "'");
            }
            var input = inputJson === undefined || inputJson === null ? undefined : JSON.parse(inputJson);
            Promise.resolve(handler(input)).then(
              function (value) {
                resolve(JSON.stringify(value === undefined ? null : value));
              },
              function (error) {
                resolve(errorJson(error));
              }
            );
          } catch (error) {
            resolve(errorJson(error));
          }
        });
      },
      function (error) {
        return errorJson(error);
      }
    );
  };

  g.__lhDisposeBackend = function __lhDisposeBackend() {
    return activation.then(
      function () {
        return cleanup ? cleanup() : undefined;
      },
      function () {
        return undefined;
      }
    );
  };
})();
