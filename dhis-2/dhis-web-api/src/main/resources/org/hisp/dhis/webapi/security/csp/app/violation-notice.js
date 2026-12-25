/*
 * DHIS2 CSP violation notice, message contract version 1.
 * Author: Morten Svanæs <msvanaes@dhis2.org>
 *
 * Core loads this script first in the <head> of every app HTML page while
 * csp.enabled and csp.violation.notice.enabled are on, except the login page
 * and the global shell. It listens for the securitypolicyviolation event of
 * this document and tells the same-origin frames above it (the global shell)
 * that the Content-Security-Policy blocked something, so the shell can tell
 * the user. It never blocks or changes the page.
 *
 * - Not framed (app opened on its own): does nothing.
 * - Posts with the page's own origin as target origin, so the browser drops
 *   the message for any frame of another origin.
 * - Posts only violations the browser enforced, not report-only ones.
 * - Sends no URL paths, query strings, line numbers or policy text: only the
 *   directive and the origin (or keyword such as "inline") that was blocked.
 * - Posts each directive and blocked source once, at most MAX_MESSAGES times
 *   per page.
 */
(function () {
  'use strict';

  var TYPE = 'dhis2.csp.violation';
  var VERSION = 1;
  var MAX_MESSAGES = 10;
  var MAX_FRAME_DEPTH = 10;
  var KEYWORD = /^[a-z][a-z-]{0,39}$/;

  if (window.parent === window) {
    return;
  }

  var script = document.currentScript;
  var app = (script && script.getAttribute('data-app')) || null;
  var entrypoint = (script && script.getAttribute('data-entrypoint')) || null;
  var origin = window.location.origin;
  var seen = {};
  var sent = 0;

  function directiveOf(event) {
    var name = String(event.effectiveDirective || event.violatedDirective || '').split(' ')[0];
    return KEYWORD.test(name) ? name : 'unknown';
  }

  function blockedOf(blockedURI) {
    var value = String(blockedURI || '');
    if (KEYWORD.test(value)) {
      return value; // inline, eval, wasm-eval, data, blob, ...
    }
    try {
      var url = new URL(value);
      return url.origin !== 'null' ? url.origin : url.protocol.replace(':', '');
    } catch (e) {
      return 'unknown';
    }
  }

  function post(message) {
    var target = window.parent;
    for (var depth = 0; depth < MAX_FRAME_DEPTH; depth++) {
      target.postMessage(message, origin);
      if (target === target.parent) {
        return;
      }
      target = target.parent;
    }
  }

  window.addEventListener(
    'securitypolicyviolation',
    function (event) {
      if (event.disposition !== 'enforce' || sent >= MAX_MESSAGES) {
        return;
      }
      var directive = directiveOf(event);
      var blocked = blockedOf(event.blockedURI);
      var key = directive + ' ' + blocked;
      if (Object.prototype.hasOwnProperty.call(seen, key)) {
        return;
      }
      seen[key] = true;
      sent++;
      var message = { type: TYPE, version: VERSION, app: app, entrypoint: entrypoint, directive: directive, blocked: blocked };
      try {
        post(message);
      } catch (e) {
        // a notice must never break the page
      }
    },
    true
  );
})();
