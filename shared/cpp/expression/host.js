// Host for the EffectCraft expression prelude. IDs remain strings, including 64-bit Android layer IDs.
function __execute(code) { "use strict"; return eval(code); }
function __h() { return __hostRequest.apply(null, arguments); }
var __hostRequest;
function layerById(id) { return thisComp.layer(String(id)); }
function controller(name) { return thisLayer.effect(name)(1).value; }
function pin(layer, name, effectIndex) { return layer.effect(effectIndex || 1)(name).value; }
function sampleImage(point, radius, post, t) { return thisLayer.sampleImage(point, radius, post, t); }
(function (comps, clocks) {
  Math.random = function() { return random(); };
  const stack = [], memo = new Map(), deps = new Map(), out = [];
  const layers = comps.map(c => new Map(c.layers.map(l => [l.id, l])));
  const group = (p, name, count, index) => [p, true, name, name, count, index || 1];
  const norm = k => String(k).toLowerCase().replace(/[ _-]/g, '');
  for (const c of comps) {
    for (const [i,l] of c.layers.entries()) {
      l.positionIndex = i + 1;
      l.props = new Map(l.tracks.map(p => [p.path, p]));
    }
  }
  function read(c,l,p,t,base) {
    if (!p || !Number.isFinite(t)) throw Error('Missing property or invalid time');
    const current = stack[stack.length-1];
    if (current && current !== p) deps.get(current).add(JSON.stringify([c,l.id,p.path]));
    const original = () => p.base === undefined ? __read(p.index,t) : p.base;
    if (base || (!p.script && !p.error)) return original();
    const key = p.index + ':' + t;
    if (memo.has(key)) return memo.get(key);
    if (stack.includes(p) || stack.length >= 32) throw Error('Circular dependency or depth limit: ' + p.path);
    if (p.error) throw Error(p.error);
    if (!deps.has(p)) deps.set(p,new Set());
    const saved = [__S,time,value,__rc,__seed,__timeless,__projectInfo];
    stack.push(p);
    try {
      let input = original();
      if (p.kind === 'path') input = new __Path(...input);
      __begin(t,input,c,l.id,p.path,p.uid,l.positionIndex,1/comps[c].fps,1,1,[100,100,100]);
      let r = __finish(__execute(p.script));
      if (r && r.__path) r = [r.__pts,r.__in,r.__out,r.__closed];
      if (p.kind === 'string') {
        if (typeof r !== 'string' || r.length > 32768) throw Error('Expected a string');
      } else if (p.kind === 'path') {
        if (!Array.isArray(r) || !Array.isArray(r[0]) || !r[0].length || r[0].length > 4096) throw Error('Expected a path');
      } else {
        if (typeof r === 'boolean') r = Number(r);
        if (Array.isArray(input) && input.length === 3 && Array.isArray(r) && r.length === 2 && p.path === 'transform.position')
          r = [r[0],r[1],input[2]];
        if (Array.isArray(input) ? !Array.isArray(r) || input.length !== r.length || !r.every(Number.isFinite) : !Number.isFinite(r))
          throw Error('Expected finite ' + (Array.isArray(input) ? input.length + 'D value' : 'number'));
      }
      memo.set(key,r);
      return r;
    } finally {
      stack.pop();
      [__S,time,value,__rc,__seed,__timeless,__projectInfo] = saved;
    }
  }
  function child(l,g,k) {
    if (!g && (k === 1 || k === 'marker')) return ['@marker',false];
    if (!g && k === 'contents') k = 'shape';
    if (g === 'effects') {
      const i = typeof k === 'number' ? k-1 : l.effects.findIndex(e => norm(e) === norm(k));
      if (i >= 0 && i < l.effects.length) return group('effect.'+i,l.effects[i],l.tracks.filter(p => p.path.startsWith('effect.'+i+'.')).length,i+1);
      const ctrl = l.tracks.find(p => p.path === 'control.'+k);
      return ctrl ? group('control.'+k,k,1) : null;
    }
    if (g.startsWith('control.')) return [g,false];
    if (!g && k === 'effects') return group('effects','Effects',l.effects.length);
    const prefix = g ? g+'.' : '';
    const choices = [...new Set(l.tracks.filter(p => p.path.startsWith(prefix)).map(p => p.path.slice(prefix.length).split('.')[0]))];
    const match = typeof k === 'number' ? choices[k-1] : choices.find(v => norm(v) === norm(k));
    if (!match) return null;
    const path = prefix + match;
    return l.props.has(path) ? [path,false] : group(path,match,l.tracks.filter(p => p.path.startsWith(path+'.')).length,choices.indexOf(match)+1);
  }
  function matrix(c,l,t) {
    let f = [1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1];
    function pre(m) {
      const b = f;
      f = b.map((_,i) => {
        const a = i & ~3, j = i % 4;
        return m[a]*b[j] + m[a+1]*b[4+j] + m[a+2]*b[8+j] + m[a+3]*b[12+j];
      });
    }
    const move = (x,y,z) => pre([1,0,0,x,0,1,0,y,0,0,1,z,0,0,0,1]);
    for (let n=0; l; n++,l=layers[c].get(l.parent)) {
      if (n>32) throw Error('Parent cycle');
      const v = name => read(c,l,l.props.get('transform.'+name),t);
      const pos=v('position'), a=v('anchorPoint'), s=v('scale'), r=-v('rotation')*Math.PI/180;
      const skew=v('skew'), sx=Math.tan(skew[0]*Math.PI/180), sy=Math.tan(skew[1]*Math.PI/180);
      const tilt=v('tilt'), x=tilt[0]*Math.PI/180, y=tilt[1]*Math.PI/180;
      const cos=Math.cos, sin=Math.sin;
      move(-a[0],-a[1],-(a[2]||0));
      pre([s[0]/100,0,0,0,0,s[1]/100,0,0,0,0,1,0,0,0,0,1]);
      pre([1,sx,0,0,sy,1,0,0,0,0,1,0,0,0,0,1]);
      pre([1,0,0,0,0,cos(x),-sin(x),0,0,sin(x),cos(x),0,0,0,0,1]);
      pre([cos(y),0,sin(y),0,0,1,0,0,-sin(y),0,cos(y),0,0,0,0,1]);
      pre([cos(r),-sin(r),0,0,sin(r),cos(r),0,0,0,0,1,0,0,0,0,1]);
      move(pos[0],pos[1],pos[2]||0);
    }
    function inverse(a,n) {
      const rows=Array.from({length:n},(_,i)=>a.slice(n*i,n*i+n).concat(Array.from({length:n},(_,j)=>+(j===i))));
      for(let i=0;i<n;i++) {
        let k=i;
        for(let j=i+1;j<n;j++) if(Math.abs(rows[j][i])>Math.abs(rows[k][i])) k=j;
        [rows[i],rows[k]]=[rows[k],rows[i]];
        const pivot=rows[i][i];
        if(Math.abs(pivot)<1e-10) return a.map(()=>NaN);
        rows[i]=rows[i].map(x=>x/pivot);
        for(let j=0;j<n;j++) if(j!==i) rows[j]=rows[j].map((x,m)=>x-rows[i][m]*rows[j][i]);
      }
      return rows.flatMap(row=>row.slice(n));
    }
    const m=[f[0],f[1],f[3],f[4],f[5],f[7],0,0,1];
    return [m,inverse(m,3),f,inverse(f,4)];
  }
  __hostRequest = function(op,c,id,a,b,d,e,h,at) {
    const sc = comps[c], l = layers[c]?.get(id);
    switch (op) {
      case __COMP: return [sc.name,sc.w,sc.h,sc.duration,1/sc.fps,sc.layers.length,1,0,sc.bg];
      case __COMPNAME: { const i = comps.findIndex(s => s.name===c); return i<0?null:i; }
      case __LAYER: {
        if (typeof id === 'number') return sc.layers[id-1]?.id ?? null;
        const ref = stack[stack.length-1]?.refs?.find(pair => pair[0]===id);
        if (ref && layers[c].has(ref[1])) return ref[1];
        return layers[c].has(id) ? id : sc.layers.find(x=>x.name===id)?.id ?? null;
      }
      case __LINFO: return [l.name,l.positionIndex,l.start,l.end,l.start,l.w,l.h,l.parent??null,l.type!=='audio',false,l.type==='camera'?'Camera':l.type,!l.hidden];
      case __CHILD: return child(l,a,b);
      case __ANCESTOR: {
        const parts=a.split('.');
        if (parts.length===b) return 'layer';
        return parts.length < b ? null : group(parts.slice(0,-b).join('.'),parts[parts.length-b-1],1);
      }
      case __PINFO: {
        const p=l.props.get(a);
        return [a.split('.').pop(),p.uid,p.kind,0,p.times,p.keys,null,l.tracks.indexOf(p)+1,a];
      }
      case __VALUE: return read(c,l,l.props.get(a),b,d);
      case __XFORM: return matrix(c,l,a);
      case __RECT: return [-l.h/2,-l.w/2,l.w,l.h];
      case __MARKERS: return (l?l.markers:sc.markers).map(m=>[m[0],0,m[1],'','','',false,'',[],false]);
      case __DOC: return {text:read(c,l,l.props.get(a),b,d),fontSize:l.size};
      case __SAMPLE: {
        return __read(l.tracks[0].index,at,a,b,d,e,h);
      }
      case __PROJ: return [8,false];
      case __SOURCE: return l.nested === undefined ? null : ['comp',l.nested];
      default: return null;
    }
  };
  // Compositions are stored parent first. Match PickedTime in scene.cpp and
  // propagate changes through deeper groups' original timing maps.
  const retimed = new Set();
  for (let c=0; c<comps.length; c++) for (const l of comps[c].layers) {
    if (l.nested !== undefined && retimed.has(c)) {
      clocks[l.nested] = __read(-l.nested,clocks[c]);
      retimed.add(l.nested);
    }
    for (const p of l.tracks) {
      if (!p.script && !p.error) continue;
      const row = {index:p.index};
      try {
        row.value = read(c,l,p,clocks[c]);
        if (l.nested !== undefined && p.path === 'frame') {
          const child = comps[l.nested];
          const count = Math.floor(Math.max(0,child.duration)*child.fps+1e-9)+1;
          const frame = Math.floor(Math.fround(row.value)+1e-4);
          const picked = frame - count*Math.floor(frame/count);
          clocks[l.nested] = Math.floor((2*picked+1)*500/child.fps)/1000;
          retimed.add(l.nested);
        }
      } catch (err) { row.error = String(err).slice(0,320); }
      row.dependencies = [...(deps.get(p)||[])].map(x=>JSON.parse(x));
      out.push(row);
    }
  }
  return JSON.stringify(out);
})
