import assert from 'node:assert/strict';

const insecureHttp = 'This link uses unencrypted HTTP.';
const localNetwork = 'This link points to a device on your local network or this computer.';
const cases = [
  ['https://example.com/mail.pdf', 'example.com', ''],
  ['http://example.com/mail.pdf', 'example.com', insecureHttp],
  ['https://127.1/mail.pdf', '127.0.0.1', localNetwork],
  ['http://printer.local/mail.pdf', 'printer.local', `${insecureHttp} ${localNetwork}`],
];

export async function checkLinkedOpening({ evaluate, click }) {
  for (const [source, host, warning] of cases) {
    await evaluate(async source => {
      const { setupLinkedOpening } = await import('./linked-opening.js');
      const panel = document.querySelector('#linked-file');
      const freshPanel = panel.cloneNode(true);
      freshPanel.hidden = true;
      const button = freshPanel.querySelector('#open-linked');
      button.textContent = 'Open linked PDF';
      button.disabled = true;
      button.removeAttribute('aria-describedby');
      panel.replaceWith(freshPanel);
      history.replaceState(null, '', '#' + new URLSearchParams({ source }));
      const report = { requests: [], status: '', opened: false };
      const publish = () => { freshPanel.dataset.testReport = JSON.stringify(report); };
      publish();
      // Exercise the click flow without displaying the native prompt or making network requests.
      chrome.permissions.contains = async () => false;
      chrome.permissions.request = async permission => {
        report.requests.push(permission);
        publish();
        return false;
      };
      setupLinkedOpening(
        async () => { report.opened = true; publish(); },
        status => { report.status = status; publish(); },
      );
    }, source);

    const state = () => evaluate(() => {
      const warning = document.querySelector('#linked-warning');
      return {
        ...JSON.parse(document.querySelector('#linked-file').dataset.testReport),
        label: document.querySelector('#linked-label').textContent,
        warning: warning.hidden ? '' : warning.textContent,
        button: document.querySelector('#open-linked').textContent,
      };
    });
    assert.deepEqual(await state(), {
      requests: [], status: '', opened: false,
      label: `Open PDF from ${host}`, warning, button: 'Open linked PDF',
    });
    await click('#open-linked');
    if (warning) {
      const firstClick = await state();
      assert.equal(firstClick.button, 'Open anyway');
      assert.equal(firstClick.warning, warning);
      assert.deepEqual(firstClick.requests, []);
      assert.equal(firstClick.opened, false);
      await click('#open-linked');
    }
    const denied = await state();
    assert.deepEqual(denied.requests, [{ origins: [new URL(source).origin + '/*'] }]);
    assert.match(denied.status, /Site access was not granted/);
    assert.equal(denied.opened, false);
    assert.equal(denied.button, 'Open linked PDF');
    if (warning) {
      await click('#open-linked');
      const retry = await state();
      assert.equal(retry.button, 'Open anyway');
      assert.equal(retry.requests.length, 1);
    }
  }
}
