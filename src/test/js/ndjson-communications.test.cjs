const {test} = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const {JSDOM} = require('jsdom');
const root = path.join(__dirname, '../../main/resources/static');

function setup(t) {
    const dom = new JSDOM(fs.readFileSync(path.join(root, 'index.html'), 'utf8'), {url:'http://localhost', runScripts:'outside-only'});
    t.after(() => dom.window.close());
    const w = dom.window;
    w.HTMLDialogElement.prototype.showModal = function () { this.open = true; };
    w.HTMLDialogElement.prototype.close = function () { this.open = false; };
    const form = w.document.querySelector('#communication-form');
    form.serialPortPicker = {prepare(){}, load(){}};
    w.eval(fs.readFileSync(path.join(root, 'communications.js'), 'utf8'));
    return {w, form};
}

test('NDJSON requires a key and source, and delegates spacing to the server', t => {
    const {w, form} = setup(t);
    w.openCommunicationDialog();
    form.elements.type.value = 'NDJSON';
    w.changeCommunicationType();
    for (const name of ['host','port','passcode','transmitSpacingMs','serialDevice']) assert.equal(form.elements[name].disabled, true, name);
    for (const name of ['apiKey','sourceId','serverUrl']) {
        assert.equal(form.elements[name].disabled, false, name);
        assert.equal(form.elements[name].required, true, name);
    }
    assert.equal(form.elements.digiPath.required, false);
    assert.equal(w.document.querySelector('#packet-direction-filter option[value=RP]').textContent, 'Recovered (log only)');
});

test('editing retains selected source and leaves the stored key out of the form', t => {
    const {w, form} = setup(t);
    w.openCommunicationDialog({type:'NDJSON', state:'PAUSED', id:'local', version:1, sourceId:'remote', serverUrl:'https://radio.example.org/'});
    assert.equal(form.elements.sourceId.value, 'remote');
    assert.equal(form.elements.apiKey.value, '');
    assert.equal(form.elements.apiKey.required, false);
});

test('discovery selects specific sources without sending the transmission key', async t => {
    const {w, form} = setup(t);
    form.elements.type.value = 'NDJSON'; w.changeCommunicationType();
    form.elements.serverUrl.value = 'https://radio.example.org/';
    form.elements.apiKey.value = 'a'.repeat(43);
    let payload;
    w.fetch = async (url, options) => {
        payload = JSON.parse(options.body);
        return {ok:true,status:200,json:async()=>[{id:'source1',label:'Radio',type:'KISS_TCP',health:'CONNECTED',txEnabled:true}]};
    };
    await w.discoverNdjsonFeeds();
    assert.deepEqual(payload, {serverUrl:'https://radio.example.org/'});
    assert.equal(form.elements.sourceId.options[1].value, 'source1');
    assert.match(form.elements.sourceId.options[1].textContent, /Radio/);
});
