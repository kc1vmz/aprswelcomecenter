const centerStatistics = (() => {
    const el = id => document.getElementById('stats-' + id);
    const dialog = document.getElementById('statistics-dialog');
    const open = document.getElementById('center-statistics');
    const label = (key, args = []) => aprswcI18n.mark('stats.' + key, args);
    const node = (tag, text) => {
        const element = document.createElement(tag);
        if (text != null) element.textContent = text;
        return element;
    };
    const tabs = ['overview','stations','regions','messages','commands','points-of-interest','events'];
    const dateFields = ['EVENT_TIME','FIRST_SEEN','LAST_SEEN','CREATED','DELETED'];
    let center, section, offset, sort, desc, sequence = 0, timer, shown;
    function dateString(date) {
        return [date.getFullYear(), String(date.getMonth()+1).padStart(2,'0'), String(date.getDate()).padStart(2,'0')].join('-');
    }
    function period() {
        const preset = el('period').value;
        let start = new Date(), end = new Date();
        start.setHours(0,0,0,0);
        end.setHours(24,0,0,0);
        if (preset === 'custom') {
            start = new Date(el('from').value + 'T00:00:00');
            end = new Date(el('to').value + 'T00:00:00');
            end.setDate(end.getDate()+1);
        } else {
            if (preset === 'yesterday') { end = new Date(start); start.setDate(start.getDate()-1); }
            if (['7','30','90'].includes(preset)) start.setDate(start.getDate()-Number(preset)+1);
            if (preset === 'month') start.setDate(1);
            if (preset === 'year') start.setMonth(0,1);
            if (preset === 'all') start = new Date(0);
        }
        if (!(start < end) || start > new Date()) throw new Error(label('invalid'));
        const params = new URLSearchParams({from:start.toISOString(),until:new Date(Math.min(end.getTime(),Date.now())).toISOString(),
            zone:Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC',sort,desc});
        if (['stations','events'].includes(section)) params.set('search',el('search').value);
        if (section === 'stations' && el('region').value) params.set('region',el('region').value);
        return params;
    }
    function query(view, params, skip, limit) {
        const q = new URLSearchParams(params);
        q.set('offset',skip);
        q.set('limit',limit);
        return requestJson('/api/v1/welcome-centers/' + center.id + '/statistics/' + view + '?' + q);
    }
    function display(key,value) {
        if (value == null) return '—';
        if (['AVAILABLE_SECONDS', 'UNAVAILABLE_SECONDS', 'CLOSED_SECONDS'].includes(key)) {
            const days = Math.floor(value / 86400);
            const hours = Math.floor(value / 3600) % 24;
            const minutes = Math.floor(value / 60) % 60;
            return days + 'd ' + hours + 'h ' + minutes + 'm ' + (value % 60) + 's';
        }
        if (dateFields.includes(key)) return new Date(value).toLocaleString();
        if (key === 'EVENT_TYPE' || key === 'ORIGIN') return label(value);
        if (key === 'AVAILABILITY' || key === 'DELIVERY_RATE') return value + '%';
        return String(value);
    }
    function cards(values) {
        el('summary').replaceChildren();
        for (const [key,value] of Object.entries(values)) {
            const card = node('div',label(key));
            card.append(node('strong',display(key,value)));
            el('summary').append(card);
        }
    }
    function table(rows) {
        const target = el('results');
        target.replaceChildren();
        if (!rows.length) { target.textContent = label('empty'); return; }
        const keys = Object.keys(rows[0]);
        const grid = node('table'), head = grid.createTHead().insertRow(), body = grid.createTBody();
        const max = Math.max(1,...rows.map(r => r.STATIONS || 0));
        keys.forEach((key,index) => {
            if (key === 'ID' || key === 'REGION_ID' || key === 'POI_ID') return;
            const button = node('button',label(key) + (sort === index+1 ? desc ? ' ↓' : ' ↑' : ''));
            button.className = 'secondary';
            button.onclick = () => { desc = sort === index+1 ? !desc : false; sort=index+1; refresh(); };
            const th = node('th');
            th.append(button);
            head.append(th);
        });
        for (const row of rows) {
            const tr = body.insertRow();
            for (const key of keys) {
                if (key === 'ID' || key === 'REGION_ID' || key === 'POI_ID') continue;
                const cell = tr.insertCell();
                cell.textContent = display(key,row[key]);
                if (section === 'overview' && key === 'STATIONS') {
                    const meter = node('meter'); meter.max=max; meter.value=row[key]; cell.append(meter);
                }
            }
        }
        target.append(grid);
    }
    async function refresh(skip=0) {
        clearTimeout(timer);
        const seq = ++sequence;
        offset = skip;
        shown = null;
        el('export').disabled = true;
        el('prev').disabled = el('next').disabled = true;
        el('message').textContent = label('loading');
        el('results').replaceChildren();
        cards({});
        try {
            const params = period();
            const view = section === 'overview' ? 'activity' : section;
            const summary = new URLSearchParams({from:params.get('from'),until:params.get('until')});
            const [page, totals, outcomes, visits] = await Promise.all([
                query(view,params,skip,50),
                section === 'overview' ? query('overview',summary,0,1) : null,
                ['overview','messages'].includes(section) ? query('delivery',summary,0,1) : null,
                section === 'overview' ? query('visits',summary,0,1) : null
            ]);
            if (seq !== sequence) return;
            el('collection').textContent = label(page.enabled ? 'enabled' : 'disabled') + (page.since ? ' · ' + label('since',[new Date(page.since).toLocaleString()]) : '');
            const metrics = {...totals?.rows[0],...outcomes?.rows[0],...visits?.rows[0]};
            cards(metrics);
            table(page.rows);
            el('message').textContent = page.rows.length ? label('range',[skip+1,skip+page.rows.length]) : '';
            el('prev').disabled = skip === 0;
            el('next').disabled = !page.more;
            shown = {view,params,metrics,seq};
            el('export').disabled = false;
        } catch(error) { if (seq === sequence) el('message').textContent = error.message; }
    }
    function choose(tab) {
        section=tab;
        sort = ['regions','points-of-interest'].includes(tab) ? 2 : 1;
        desc = ['overview','events'].includes(tab);
        el('search').value = '';
        el('region').value = '';
        el('search').parentElement.hidden = !['stations','events'].includes(tab);
        el('region').parentElement.hidden = tab !== 'stations';
        for (const button of el('tabs').children) {
            button.className = button.dataset.tab === tab ? '' : 'secondary';
            button.setAttribute('aria-pressed',button.dataset.tab === tab);
        }
        refresh();
    }
    for (const tab of tabs) {
        const button=node('button',label(tab));
        button.dataset.tab=tab;
        button.onclick=()=>choose(tab);
        el('tabs').append(button);
    }
    for (const key of ['today','yesterday','7','30','90','month','year','all','custom'])
        el('period').add(new Option(label(key),key));
    el('period').value='30';
    el('period').onchange=()=>{
        el('from').parentElement.hidden = el('to').parentElement.hidden = el('period').value !== 'custom';
        refresh();
    };
    for (const id of ['region','from','to','refresh']) el(id)[id==='refresh'?'onclick':'onchange']=()=>refresh();
    el('search').oninput=()=>{clearTimeout(timer);timer=setTimeout(()=>refresh(),250);};
    el('next').onclick=()=>refresh(offset+50);
    el('prev').onclick=()=>refresh(Math.max(0,offset-50));
    dialog.querySelectorAll('[data-stats-close]').forEach(button=>button.onclick=()=>dialog.close());
    dialog.onclose=()=>{++sequence;clearTimeout(timer);};
    open.onclick=()=>{
        el('center').textContent = center.name + ' (' + center.callsign + ')';
        el('collection').textContent='';
        el('region').replaceChildren(new Option(label('allRegions'),''));
        for(const r of center.regions || []) el('region').add(new Option(r.name,r.id));
        if(!el('to').value) {
            const date=new Date();
            el('to').value=dateString(date);
            date.setDate(date.getDate()-29);
            el('from').value=dateString(date);
        }
        dialog.showModal();
        choose('overview');
    };
    el('export').onclick=async()=>{
        if(!shown)return;
        const {view,params,metrics,seq}=shown;
        el('export').disabled=true;
        const lines=['\uFEFF'];
        function line(values) {
            lines.push(values.map(v=> {
                const text=String(v ?? '');
                return '"' + (/^\s*[=+@-]/.test(text) ? "'" : '') + text.replaceAll('"','""') + '"';
            }).join(',')+'\r\n');
        }
        try {
            if(Object.keys(metrics).length){line(Object.keys(metrics));line(Object.values(metrics));line([]);}
            for(let skip=0;;skip+=1000){
                const page=await query(view,params,skip,1000);
                if(seq!==sequence)return;
                if(!skip && page.rows.length)line(Object.keys(page.rows[0]));
                page.rows.forEach(row=>line(Object.values(row)));
                if(!page.more)break;
            }
            const link=node('a');
            link.href=URL.createObjectURL(new Blob(lines,{type:'text/csv;charset=utf-8'}));
            link.download=center.callsign+'-'+section+'.csv';
            link.click();
            setTimeout(()=>URL.revokeObjectURL(link.href),1000);
        }catch(error){el('message').textContent=error.message;}
        finally{if(seq===sequence)el('export').disabled=false;}
    };
    return {reset(value){
        center=value;
        open.hidden=!value;
        document.getElementById('collect-statistics').checked=!!value?.statisticsEnabled;
    }};
})();
