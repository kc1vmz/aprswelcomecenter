const {test} = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const {JSDOM} = require('jsdom');
const read = name => fs.readFileSync('src/main/resources/static/' + name, 'utf8');

test('station preview uses the most recent eligible connection and leaves APRS-IS alone', async () => {
    const dom = new JSDOM(read('index.html'), {runScripts:'outside-only'});
    const w = dom.window;
    w.aprswcI18n = {mark:key => key};
    w.requestJson = async () => ['offline','lora'];
    w.eval(read('digipeater-path.js'));
    const api = w.digiPaths;
    const path = {mode:'CUSTOM', path:'LONG-LORA-88'};
    api.load('center',path);
    api.load('poi',{mode:'DIRECT'});
    assert.equal(api.value('center').path,path.path);
    assert.equal(api.value('poi').path,null);
    api.station({id:'station',pathOverride:path});
    const select = {value:''};
    const output = w.document.getElementById('effective-path');
    api.preview(select, ['TNC2_TCP','APRS_IS','KISS_TCP'].map((type,i) =>
        ({configuration:{id:['lora','is','radio'][i],type,digiPath:'WIDE2-1'}})));
    await select.onchange();
    assert.match(output.textContent,/LONG-LORA-88/);
    select.value='is';
    await select.onchange();
    assert.match(output.textContent,/TCPIP[*]/);
    select.value='radio';
    await select.onchange();
    assert.match(output.textContent,/unsupported/);
    dom.window.close();
});
