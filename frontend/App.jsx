import React, {useEffect, useState} from 'react';
import {createRoot} from 'react-dom/client';

function rgb({hue, saturation}) {
  return [5, 3, 1].map(n => {
    const k = (n + hue / 60) % 6;
    return Math.round(255 * (1 - saturation / 100 * Math.max(0, Math.min(k, 4-k, 1))));
  });
}

function ColorBoard({value, disabled, send}) {
  const [preview, setPreview] = useState(null);
  const point = preview ?? value;
  const hex = '#' + rgb(point).map(c => c.toString(16).padStart(2, '0')).join('');

  function pick(event) {
    const rect = event.currentTarget.getBoundingClientRect();
    const clamp = n => Math.max(0, Math.min(1, n));
    return {
      hue: 360 * clamp((event.clientX - rect.left) / rect.width),
      saturation: 100 * (1 - clamp((event.clientY - rect.top) / rect.height))
    };
  }

  return <>
    <div className="row section">
      <label htmlFor="color">RGB color</label>
      <input id="color" type="color" value={hex} onChange={event => {
        const channels = event.target.value.slice(1).match(/../g).map(c => parseInt(c, 16));
        send(channels);
      }}/>
    </div>
    <div id="board" aria-hidden="true"
      onPointerDown={e => {
        if (disabled || !e.isPrimary || e.button !== 0) return;
        e.currentTarget.setPointerCapture(e.pointerId);
        setPreview(pick(e));
      }}
      onPointerMove={e => {
        if (e.currentTarget.hasPointerCapture(e.pointerId)) setPreview(pick(e));
      }}
      onLostPointerCapture={() => setPreview(null)}
      onPointerUp={e => {
        if (!disabled && e.currentTarget.hasPointerCapture(e.pointerId)) send(rgb(pick(e)));
      }}>
      <div id="dot" style={{left: point.hue/3.6+'%', top: 100-point.saturation+'%', background: hex}}/>
    </div>
  </>;
}

async function request(id, command) {
  const response = await fetch('/lamps/' + id + '/' + command,
    {method: command === 'status' ? 'GET' : 'PUT'});
  const data = await response.json();
  if (!response.ok) throw Error(data.message);
  return data;
}

function App() {
  const [lamp, setLamp] = useState('1');
  const [state, setState] = useState(null);
  const [busy, setBusy] = useState(true);
  const [error, setError] = useState('');
  const [level, setLevel] = useState(100);

  async function sync(id, command) {
    setBusy(true);
    setError('');
    try {
      if (command) await request(id, command);
      const data = await request(id, 'status');
      setState(data);
      setLevel(data.brightness);
    } catch (err) {
      setState(null);
      setLevel(100);
      setError(err.message);
    } finally {
      setBusy(false);
    }
  }
  useEffect(() => { sync(lamp); }, [lamp]);
  const send = command => sync(lamp, command);
  const on = state?.on;
  return <main>
    <header>
      <svg width="40" height="40" viewBox="0 0 24 24" fill="none" stroke="currentColor"
        strokeWidth="1.8" strokeLinecap="round" aria-hidden="true">
        <path d="M9 17c0-4-4-4-4-9a7 7 0 0 1 14 0c0 5-4 5-4 9zM9 20h6m-5 3h4"/>
      </svg>
      <h1>Lamp controls</h1>
      <span id="status" role="status" data-on={busy ? undefined : on}>
        {busy ? 'Checking…' : !state ? 'Unknown' : on ? 'On' : 'Off'}
      </span>
    </header>
    <div className="row section">
      <select aria-label="Lamp" disabled={busy} value={lamp} onChange={e => {
        setState(null);
        setLamp(e.target.value);
      }}>
        <option value="1">Lamp 1</option><option value="2">Lamp 2</option>
      </select>
      <button id="refresh" disabled={busy} aria-label="Refresh lamp status" onClick={() => sync(lamp)}>↻</button>
    </div>
    <fieldset disabled={busy}>
      <div className="row">
        <button aria-pressed={on === true} onClick={() => send('power/on')}>On</button>
        <button aria-pressed={on === false} onClick={() => send('power/off')}>Off</button>
      </div>
      <ColorBoard value={state ?? {hue:0, saturation:0}} disabled={busy}
        send={channels => send('rgb/' + channels.map(c => Math.round(c * (level || 100)/100)).join('/'))}/>
      <div className="row section">
        <label htmlFor="level">Brightness</label><output htmlFor="level">{state ? level + '%' : '—'}</output>
      </div>
      <input type="range" min="0" max="100" id="level" value={level}
        onChange={e => setLevel(Number(e.target.value))}
        onPointerUp={e => send('brightness/' + e.currentTarget.value)}
        onKeyUp={e => {
          if (e.key.startsWith('Arrow') || ['Home','End','PageUp','PageDown'].includes(e.key))
            send('brightness/' + e.currentTarget.value);
        }}/>
    </fieldset>
    {error && <p id="message" role="alert">{error}</p>}
  </main>;
}

createRoot(document.getElementById('root')).render(<App/>);
