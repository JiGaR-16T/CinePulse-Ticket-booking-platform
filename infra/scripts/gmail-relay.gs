/**
 * CinePulse HTTPS Gmail Relay (Google Apps Script Web App)
 *
 * Sends booking confirmation QR ticket stubs and password reset links
 * directly from the signed-in Gmail account (cinepulse.ticket@gmail.com)
 * over HTTPS port 443 — bypassing Render Free's blocked SMTP ports (25/465/587).
 *
 * Setup:
 * 1. Open https://script.google.com while signed in as cinepulse.ticket@gmail.com
 * 2. New Project -> paste this entire file into Code.gs -> Save
 * 3. Project Settings -> Script Properties -> add property:
 *      Name:  MAIL_SECRET
 *      Value: (the secret from your local infra/secrets/gmail-script.env)
 * 4. Deploy -> New deployment -> Type: Web app
 *      Execute as:      Me (cinepulse.ticket@gmail.com)
 *      Who has access:  Anyone
 * 5. Copy the Web app URL (https://script.google.com/macros/s/.../exec)
 *    and set on Render:
 *      GMAIL_SCRIPT_ENABLED=true
 *      GMAIL_SCRIPT_URL=<Web app URL>
 *      GMAIL_SCRIPT_SECRET=<same MAIL_SECRET>
 */
function doPost(e) {
  try {
    var expected = PropertiesService.getScriptProperties().getProperty('MAIL_SECRET') || '';
    if (!expected) {
      return jsonOut({ ok: false, error: 'MAIL_SECRET not configured' });
    }
    var payload = JSON.parse((e && e.postData && e.postData.contents) || '{}');
    if (!safeEquals(String(payload.secret || ''), expected)) {
      return jsonOut({ ok: false, error: 'Unauthorized' });
    }
    var to = String(payload.to || '').trim();
    var subject = String(payload.subject || '').trim();
    var html = String(payload.html || '');
    var senderName = String(payload.name || 'CinePulse').trim() || 'CinePulse';
    if (!to || !subject || !html) {
      return jsonOut({ ok: false, error: 'Missing required fields' });
    }

    var options = {
      htmlBody: html,
      name: senderName
    };
    if (payload.qrBase64) {
      var bytes = Utilities.base64Decode(String(payload.qrBase64));
      options.inlineImages = {
        'ticket-qr': Utilities.newBlob(bytes, 'image/png', 'ticket-qr.png')
      };
    }

    GmailApp.sendEmail(to, subject, '', options);
    return jsonOut({ ok: true });
  } catch (err) {
    return jsonOut({ ok: false, error: String(err && err.message ? err.message : err) });
  }
}

function safeEquals(a, b) {
  if (a.length !== b.length) return false;
  var diff = 0;
  for (var i = 0; i < a.length; i++) {
    diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  }
  return diff === 0;
}

function jsonOut(obj) {
  return ContentService
    .createTextOutput(JSON.stringify(obj))
    .setMimeType(ContentService.MimeType.JSON);
}
