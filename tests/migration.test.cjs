const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const {JSDOM} = require('jsdom');
const read = name => fs.readFileSync('src/main/resources/static/' + name, 'utf8');

test('migration previews the selected file and waits for confirmation before creating', async () => {
    const dom = new JSDOM(read('index.html'), {runScripts:'outside-only'});
    const w = dom.window;
    const el = id => w.document.getElementById(id);
    const calls = [];
    w.aprswcI18n = {mark:key => key};
    w.requestJson = async (url, options) => {
        calls.push(url);
        assert.equal(options.body, '{"formatVersion":1}');
        return {id:'new', expired:1, topics:1};
    };
    w.refreshWelcomeCenters = async () => calls.push('refresh');
    w.openEditDialog = id => calls.push(id);
    w.HTMLDialogElement.prototype.showModal = function () {this.open = true;};
    w.HTMLDialogElement.prototype.close = function () {this.open = false;};
    w.eval(read('migration.js'));
    const file = el('migration-file');
    Object.defineProperty(file, 'files', {value:[{text:async () => '{"formatVersion":1}'}]});
    await file.onchange();
    assert.deepEqual(calls, ['/api/v1/welcome-centers/exportData/validation']);
    assert.match(el('migration-warning').textContent,/expired.*topics/);
    await el('migration-action').onclick();
    assert.deepEqual(calls.slice(1), ['/api/v1/welcome-centers/exportData','refresh']);
    assert.equal(el('migration-message').textContent,'migration.review');
    el('migration-action').onclick();
    assert.equal(calls.at(-1),'new');
    dom.window.close();
});

test('export downloads saved JSON and blocks unsaved symbol changes', async () => {
    const dom = new JSDOM(read('index.html'), {runScripts:'outside-only'});
    const w = dom.window;
    w.aprswcI18n = {mark:key => key};
    w.editingCenterId = 'first';
    w.welcomeCenters = new Map([['first', {symbolId:'/', symbolCode:'c'}]]);
    w.requestJson = async url => {
        assert.equal(url, '/api/v1/welcome-centers/first/exportData');
        return {welcomeCenter:{callsign:'W1MIG'}};
    };
    w.URL.createObjectURL = () => 'blob:test';
    const downloads = [];
    w.HTMLAnchorElement.prototype.click = function () { downloads.push(this.download); };
    w.eval(read('migration.js') + '\ncenterMigration.reset("first");');
    const button = w.document.getElementById('export-center');
    await button.onclick();
    w.document.getElementById('center-form').elements.symbolId.value = 'alternate';
    await button.onclick();
    assert.deepEqual(downloads, ['W1MIG-welcome-center.json']);
    assert.equal(w.document.getElementById('form-message').textContent, 'migration.save');
    dom.window.close();
});
