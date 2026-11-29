// Debug aid (web/serve.py --gltrace): put in front of flipendo.js, so it runs in the page and in the engine's worker. Wraps every
// WebGL2 call, asks getError() after it and reports the first calls that raised one (function, error, first arguments).
(function () {
  if (typeof WebGL2RenderingContext === 'undefined') return;
  var P = WebGL2RenderingContext.prototype, ge = P.getError, n = 0, MAX = 60;
  var inWorker = typeof importScripts === 'function';
  var names = { 1280: 'INVALID_ENUM', 1281: 'INVALID_VALUE', 1282: 'INVALID_OPERATION', 1285: 'OUT_OF_MEMORY', 1286: 'INVALID_FRAMEBUFFER_OPERATION' };
  // the worker has no console the page can see: its reports go over a BroadcastChannel to the page, which logs them
  var channel = new BroadcastChannel('gltrace');
  if (!inWorker) channel.onmessage = function (m) { console.log(m.data); };
  // what is bound when a clear fails: the status, the draw buffers, each attachment's type, format and component type
  function describeFramebuffer(gl) {
    try {
      var fb = gl.getParameter(gl.DRAW_FRAMEBUFFER_BINDING);
      var out = 'drawFBO=' + (fb ? 'fbo' : 'default') + ' status=0x' + gl.checkFramebufferStatus(gl.DRAW_FRAMEBUFFER).toString(16);
      out += ' drawBuffer0=0x' + gl.getParameter(gl.DRAW_BUFFER0).toString(16) + ' colorMask=' + gl.getParameter(gl.COLOR_WRITEMASK) + ' depthMask=' + gl.getParameter(gl.DEPTH_WRITEMASK);
      if (fb) {
        [gl.COLOR_ATTACHMENT0, gl.DEPTH_ATTACHMENT, gl.DEPTH_STENCIL_ATTACHMENT].forEach(function (att) {
          var t = gl.getFramebufferAttachmentParameter(gl.DRAW_FRAMEBUFFER, att, gl.FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE);
          var ct = t ? gl.getFramebufferAttachmentParameter(gl.DRAW_FRAMEBUFFER, att, gl.FRAMEBUFFER_ATTACHMENT_COMPONENT_TYPE) : 0;
          out += ' | att0x' + att.toString(16) + ' type=0x' + (t || 0).toString(16) + ' comp=0x' + (ct || 0).toString(16);
        });
      }
      if (fb) {
        // a texture that is both attached to the framebuffer and bound to a texture unit is a feedback loop: report the units
        var objs = [gl.COLOR_ATTACHMENT0, gl.DEPTH_ATTACHMENT].map(function (att) {
          return gl.getFramebufferAttachmentParameter(gl.DRAW_FRAMEBUFFER, att, gl.FRAMEBUFFER_ATTACHMENT_OBJECT_NAME);
        });
        var active = gl.getParameter(gl.ACTIVE_TEXTURE), hits = [];
        for (var u = 0; u < 32; u++) {
          gl.activeTexture(gl.TEXTURE0 + u);
          var b2 = gl.getParameter(gl.TEXTURE_BINDING_2D), b3 = gl.getParameter(gl.TEXTURE_BINDING_2D_ARRAY);
          if (b2 && (b2 === objs[0] || b2 === objs[1])) hits.push('unit' + u + (b2 === objs[0] ? '=color' : '=depth'));
          if (b3 && (b3 === objs[0] || b3 === objs[1])) hits.push('unit' + u + '(array)');
        }
        gl.activeTexture(active);
        out += ' feedback=[' + hits.join(',') + ']';
      }
      out += ' ext=' + (gl.getSupportedExtensions() || []).filter(function (x) { return /color_buffer/.test(x); }).join(',');
      return out;
    } catch (ex) { return 'describe failed: ' + ex; }
  }
  function report(t) { if (inWorker) channel.postMessage(t); else console.log(t); }
  Object.getOwnPropertyNames(P).forEach(function (k) {
    var d = Object.getOwnPropertyDescriptor(P, k);
    var f = d && d.value;
    if (typeof f !== 'function' || k === 'getError' || k === 'constructor') return;
    P[k] = function () {
      var r = f.apply(this, arguments);
      if (n < MAX) {
        var e = ge.call(this);
        if (e) {
          n++;
          var a = Array.prototype.slice.call(arguments, 0, 5).map(function (x) {
            return x && typeof x === 'object' ? Object.prototype.toString.call(x) : String(x);
          }).join(', ');
          report('GLTRACE ' + k + '(' + a + ') -> ' + (names[e] || e));
          if (k === 'clear' && n <= 2) report('GLTRACE   ' + describeFramebuffer(this));
        }
      }
      return r;
    };
  });
})();
