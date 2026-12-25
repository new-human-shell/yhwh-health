'use strict';
const HistoryData = (() => {
  const minute = 60000, day = 86400000;
  const pad = n => String(n).padStart(2,'0');
  const dateKey = t => {
    const d = new Date(t);
    return d.getFullYear()+'-'+pad(d.getMonth()+1)+'-'+pad(d.getDate());
  };
  const dayStart = key => new Date(key+'T00:00:00').getTime();
  function shifted(key, n) {
    const d = new Date(dayStart(key)); d.setDate(d.getDate()+n); return dateKey(d);
  }
  function valid(condition) { if (!condition) throw Error('Invalid or unsupported YHWH Health backup.'); }
  const int = n => Number.isSafeInteger(n) && n >= 0 && n <= 2147483647;
  function parse(raw) {
    const data = JSON.parse(raw);
    valid(data && data.format==='yhwh-health/1' && Array.isArray(data.steps) && Array.isArray(data.sleep));
    const dates = new Set(), ends = new Set();
    for (const row of data.steps) {
      valid(row && /^\d{4}-\d{2}-\d{2}$/.test(row.date) && row.date >= '1970' && row.date < '2201' &&
        new Date(row.date+'T00:00:00Z').toJSON()?.slice(0,10)===row.date && !dates.has(row.date) &&
        int(row.total) && Array.isArray(row.minutes) && row.minutes.length<=3000);
      dates.add(row.date);
      const seen = new Set(); let sum = 0;
      const midnight = Date.parse(row.date+'T00:00:00Z')/minute;
      for (const m of row.minutes) {
        valid(Array.isArray(m) && m.length===3 && Number.isSafeInteger(m[0]) && !seen.has(m[0]) &&
          m[0]>=midnight-1080 && m[0]<midnight+2520 && int(m[1]) && m[1]>0 && int(m[2]) && m[2]<=m[1]);
        seen.add(m[0]); sum+=m[1];
      }
      valid(sum<=row.total);
    }
    valid(data.sleep.length<=100000);
    for (const row of data.sleep) {
      valid(row && typeof row.start==='string' && typeof row.end==='string' &&
        /(Z|[+-]\d\d:\d\d)$/.test(row.start) && /(Z|[+-]\d\d:\d\d)$/.test(row.end));
      const a=Date.parse(row.start), b=Date.parse(row.end);
      valid(a>=0 && b>a && b-a<=7*day && b<7300000000000 && !ends.has(b) &&
        (row.incomplete===undefined || typeof row.incomplete==='boolean'));
      ends.add(b);
    }
    return data;
  }
  function empty() { return {format:'yhwh-health/1',zone:Intl.DateTimeFormat().resolvedOptions().timeZone,steps:[],sleep:[]}; }
  function mergeDay(left,right) {
    const map = new Map(left.minutes.map(m=>[m[0],m]));
    for(const row of right.minutes) {
      const p=map.get(row[0]);
      if(!p || row[1]>p[1] || (row[1]===p[1] && row[2]<p[2])) map.set(row[0],row);
    }
    const minutes=[...map.values()].sort((a,b)=>a[0]-b[0]);
    return {date:left.date,total:Math.max(left.total,right.total,minutes.reduce((s,m)=>s+m[1],0)),minutes};
  }
  function merge(left,right) {
    const dates=new Map(left.steps.map(r=>[r.date,r]));
    for(const r of right.steps) dates.set(r.date,dates.has(r.date)?mergeDay(dates.get(r.date),r):r);
    const nights=new Map(right.sleep.map(s=>[Date.parse(s.end),s]));
    for(const s of left.sleep) nights.set(Date.parse(s.end),s);
    return {...left,steps:[...dates.values()].sort((a,b)=>a.date.localeCompare(b.date)),sleep:[...nights.values()].sort((a,b)=>Date.parse(b.end)-Date.parse(a.end))};
  }
  function asleep(rows,start,end) {
    const intervals=rows.map(r=>[Math.max(start,+new Date(r.start)),Math.min(end,+new Date(r.end))])
      .filter(([a,b])=>b>a).sort((a,b)=>a[0]-b[0]);
    let total=0,until=-Infinity;
    for(const [a,b] of intervals) { total+=Math.max(0,b-Math.max(a,until)); until=Math.max(until,b); }
    return total;
  }
  return {minute,day,pad,dateKey,dayStart,shifted,empty,parse,mergeDay,merge,asleep};
})();
if (typeof module!=='undefined') module.exports=HistoryData;
