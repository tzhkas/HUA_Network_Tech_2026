import { useRef, useState, useEffect, useCallback } from 'react'
import {
  loadPdfDocument,
  getPdfInfo,
  generateThumbnails
} from './pdf/pdfProcessor'
import ManualViewer from './ManualViewer'
import { API_BASE } from './config'
import './App.css'

export default function App() {
  // Global backend state
  const [backendStatus, setBackendStatus] = useState(null)
  const [availableSets, setAvailableSets] = useState([])
  const [roomsData, setRoomsData] = useState({ totalRooms: 0, totalConnected: 0, rooms: [] })

  // Active session: null = Lobby (Create / Join), object = inside a room
  // { roomCode, setId, totalBuilders, slot, playerName, role, startStep, endStep, isHost }
  const [session, setSession] = useState(null)
  // Lobby step: null = 2 discreet choice blocks | 'create' | 'join'
  const [lobbyMode, setLobbyMode] = useState(null)
  // For the room creator: 'instructions' | 'dashboard'
  const [hostTab, setHostTab] = useState('instructions')

  // Lobby: Create Room form
  const [createSetId, setCreateSetId] = useState('10334')
  const [createBuilders, setCreateBuilders] = useState(2)
  const [createName, setCreateName] = useState('')
  const [createError, setCreateError] = useState('')
  const [creating, setCreating] = useState(false)

  // Lobby: Join Room form
  const [joinCode, setJoinCode] = useState('')
  const [joinName, setJoinName] = useState('')
  const [joinError, setJoinError] = useState('')
  const [joining, setJoining] = useState(false)

  // Player step reporting (available to both host and joined players)
  const [stepInput, setStepInput] = useState('')
  const [stepMessage, setStepMessage] = useState('')
  const [stepError, setStepError] = useState('')

  // Host Room Dashboard: Add Builder form
  const [newBuilderName, setNewBuilderName] = useState('')
  const [builderActionError, setBuilderActionError] = useState('')

  // Host Room Dashboard: PDF Upload / Preview / Remove
  const [pdfDocument, setPdfDocument] = useState(null)
  const [pdfName, setPdfName] = useState('')
  const [pdfInfo, setPdfInfo] = useState(null)
  const [thumbnails, setThumbnails] = useState([])
  const [loadingPdf, setLoadingPdf] = useState(false)
  const [pdfProgress, setPdfProgress] = useState(0)
  const [pdfError, setPdfError] = useState('')
  const [startPage, setStartPage] = useState(1)
  const [endPage, setEndPage] = useState(1)

  const inputRef = useRef(null)
  const pdfSessionRef = useRef(0)

  const fetchRooms = useCallback(async () => {
    try {
      const res = await fetch(`${API_BASE}/api/rooms`)
      if (res.ok) {
        setRoomsData(await res.json())
      }
    } catch {
      setRoomsData({ totalRooms: 0, totalConnected: 0, rooms: [] })
    }
  }, [])

  useEffect(() => {
    async function checkBackend() {
      try {
        const res = await fetch(`${API_BASE}/api/status`)
        if (res.ok) {
          setBackendStatus(await res.json())
        } else {
          setBackendStatus(null)
        }
      } catch {
        setBackendStatus(null)
      }
    }

    async function loadSets() {
      try {
        const res = await fetch(`${API_BASE}/api/sets`)
        if (res.ok) {
          const data = await res.json()
          setAvailableSets(data)
          if (data.length > 0) {
            setCreateSetId(prev => prev || data[0].setId)
          }
        }
      } catch {
        // ignore offline
      }
    }

    checkBackend()
    loadSets()
    fetchRooms()
    const timer = setInterval(() => {
      checkBackend()
      fetchRooms()
    }, 2000)
    return () => clearInterval(timer)
  }, [fetchRooms])

  // Derive live room and current builder progress from polled roomsData
  const currentRoom = session
    ? roomsData.rooms.find(r => r.roomCode === session.roomCode) || null
    : null
  const myLiveBuilder = currentRoom && session
    ? currentRoom.builders.find(b => b.slot === session.slot) || null
    : null
  const myCurrentStep = myLiveBuilder ? myLiveBuilder.currentStep : (session ? session.startStep - 1 : 0)
  const myProgressPercent = myLiveBuilder ? myLiveBuilder.progressPercent : 0

  async function handleCreateRoom(event) {
    event.preventDefault()
    setCreateError('')
    const hostName = createName.trim() || 'Host'
    setCreating(true)
    try {
      const createRes = await fetch(
        `${API_BASE}/api/room-create?setId=${encodeURIComponent(createSetId)}&builders=${createBuilders}`,
        { method: 'POST' }
      )
      const roomData = await createRes.json()
      if (!createRes.ok) {
        setCreateError(roomData.error || 'Could not create the room.')
        return
      }

      // Automatically assign the creator to Slot 1 so they also get building instructions
      const joinRes = await fetch(
        `${API_BASE}/api/room-join?room=${encodeURIComponent(roomData.roomCode)}&name=${encodeURIComponent(hostName)}`,
        { method: 'POST' }
      )
      const joinData = await joinRes.json()
      if (!joinRes.ok) {
        setCreateError(joinData.error || 'Room created, but failed to assign host slot.')
        return
      }

      setSession({ ...joinData, playerName: hostName, isHost: true })
      setStepInput(String(joinData.startStep))
      setStepMessage('')
      setStepError('')
      setHostTab('dashboard')
      await fetchRooms()
    } catch {
      setCreateError('Server is offline.')
    } finally {
      setCreating(false)
    }
  }

  async function handleJoinRoom(event) {
    event.preventDefault()
    setJoinError('')
    const cleanCode = joinCode.trim()
    const cleanName = joinName.trim()
    if (!/^\d{4}$/.test(cleanCode) || !cleanName) {
      setJoinError('Enter a 4-digit room code and your builder name.')
      return
    }
    setJoining(true)
    try {
      const res = await fetch(
        `${API_BASE}/api/room-join?room=${encodeURIComponent(cleanCode)}&name=${encodeURIComponent(cleanName)}`,
        { method: 'POST' }
      )
      const data = await res.json()
      if (!res.ok) {
        setJoinError(
          data.error === 'ROOM_NOT_FOUND' ? 'No room found with this code.' :
          data.error === 'ROOM_FULL' ? 'This room is already full.' :
          'Enter a valid 4-digit code and your name.'
        )
        return
      }

      setSession({ ...data, playerName: cleanName, isHost: false })
      setStepInput(String(data.startStep))
      setStepMessage('')
      setStepError('')
      await fetchRooms()
    } catch {
      setJoinError('Server is offline.')
    } finally {
      setJoining(false)
    }
  }

  async function handleLeaveRoom() {
    if (session && !session.isHost) {
      try {
        await fetch(
          `${API_BASE}/api/room-remove-builder?room=${encodeURIComponent(session.roomCode)}&slot=${session.slot}`,
          { method: 'POST' }
        )
      } catch {
        // best-effort cleanup
      }
    }
    await removePdf()
    setSession(null)
    setLobbyMode(null)
    setStepMessage('')
    setStepError('')
    setBuilderActionError('')
    fetchRooms()
  }

  async function handleReportStep(event) {
    event.preventDefault()
    if (!session) return
    setStepError('')
    setStepMessage('')
    const targetStep = Number(stepInput)
    if (!Number.isInteger(targetStep)) {
      setStepError('Enter a valid step number.')
      return
    }
    try {
      const res = await fetch(
        `${API_BASE}/api/step-done?room=${encodeURIComponent(session.roomCode)}&slot=${session.slot}&step=${targetStep}`,
        { method: 'POST' }
      )
      const data = await res.json()
      if (res.ok) {
        setStepMessage(`Step ${targetStep} completed!`)
        const nextStep = Math.min(session.endStep, targetStep + 1)
        setStepInput(String(nextStep))
        await fetchRooms()
      } else {
        setStepError(data.error || 'Could not record step.')
      }
    } catch {
      setStepError('Server is offline.')
    }
  }

  // Host-only: Add builder to room
  async function handleAddBuilder(event) {
    event.preventDefault()
    if (!session?.isHost) return
    setBuilderActionError('')
    const name = newBuilderName.trim()
    if (!name) {
      setBuilderActionError('Enter a builder name to add.')
      return
    }
    try {
      const res = await fetch(
        `${API_BASE}/api/room-join?room=${encodeURIComponent(session.roomCode)}&name=${encodeURIComponent(name)}`,
        { method: 'POST' }
      )
      const data = await res.json()
      if (!res.ok) {
        setBuilderActionError(
          data.error === 'ROOM_FULL' ? 'Room is already at max capacity.' : (data.error || 'Could not add builder.')
        )
        return
      }
      setNewBuilderName('')
      await fetchRooms()
    } catch {
      setBuilderActionError('Server is offline.')
    }
  }

  // Host-only: Remove builder from room
  async function handleRemoveBuilder(slot) {
    if (!session?.isHost) return
    setBuilderActionError('')
    try {
      const res = await fetch(
        `${API_BASE}/api/room-remove-builder?room=${encodeURIComponent(session.roomCode)}&slot=${slot}`,
        { method: 'POST' }
      )
      if (!res.ok) {
        const data = await res.json()
        setBuilderActionError(data.error || 'Could not remove builder.')
        return
      }
      await fetchRooms()
    } catch {
      setBuilderActionError('Server is offline.')
    }
  }

  // Host-only: PDF upload / remove
  async function handleFile(file) {
    if (!file) return

    if (
      file.type !== 'application/pdf' &&
      !file.name.toLowerCase().endsWith('.pdf')
    ) {
      setPdfError('Please select a valid PDF document.')
      return
    }

    if (file.size === 0) {
      setPdfError('The selected file is empty.')
      return
    }

    const sessionId = ++pdfSessionRef.current

    setPdfError('')
    setLoadingPdf(true)
    setPdfProgress(0)
    setThumbnails([])
    setPdfInfo(null)

    const previousDoc = pdfDocument
    setPdfDocument(null)
    if (previousDoc) {
      try {
        await previousDoc.destroy()
      } catch {
        // ignore cleanup error
      }
    }

    let document = null
    try {
      document = await loadPdfDocument(file)
      if (pdfSessionRef.current !== sessionId) {
        try { await document.destroy() } catch { /* ignore */ }
        return
      }

      const info = getPdfInfo(document)
      setPdfDocument(document)
      setPdfName(file.name)
      setPdfInfo(info)
      setStartPage(1)
      setEndPage(info.totalPages)

      const images = await generateThumbnails(
        document,
        ({ completed, total }) => {
          if (pdfSessionRef.current === sessionId) {
            setPdfProgress(Math.round((completed / total) * 100))
          }
        },
        160,
        () => pdfSessionRef.current !== sessionId
      )

      if (pdfSessionRef.current !== sessionId || !images) {
        try { await document.destroy() } catch { /* ignore */ }
        return
      }

      setThumbnails(images)
    } catch (err) {
      if (pdfSessionRef.current !== sessionId) return
      console.error('PDF processing error:', err)
      setPdfError(err.message || 'Could not process this PDF.')
      setPdfDocument(null)
      setPdfInfo(null)
    } finally {
      if (pdfSessionRef.current === sessionId) {
        setLoadingPdf(false)
      }
    }
  }

  async function removePdf() {
    pdfSessionRef.current += 1
    const docToDestroy = pdfDocument

    setPdfDocument(null)
    setPdfName('')
    setPdfInfo(null)
    setThumbnails([])
    setLoadingPdf(false)
    setPdfProgress(0)
    setStartPage(1)
    setEndPage(1)
    setPdfError('')

    if (inputRef.current) inputRef.current.value = ''

    if (docToDestroy) {
      try {
        await docToDestroy.destroy()
      } catch {
        // ignore cleanup error
      }
    }
  }

  function updateStart(value) {
    const number = Number(value)
    if (!pdfInfo || !Number.isInteger(number)) return
    setStartPage(Math.max(1, Math.min(number, endPage)))
  }

  function updateEnd(value) {
    const number = Number(value)
    if (!pdfInfo || !Number.isInteger(number)) return
    setEndPage(Math.min(pdfInfo.totalPages, Math.max(number, startPage)))
  }

  const selectedPages = pdfInfo ? endPage - startPage + 1 : 0
  const setMeta = session ? availableSets.find(s => s.setId === session.setId) : null

  // =========================================================================
  // LOBBY SCREEN: 2 Discreet Choice Blocks ("Create" / "Join") -> Form
  // =========================================================================
  if (!session) {
    return (
      <div className="lobby-page">
        <header className="lobby-header">
          <div className="brand lobby-brand">
            <div className="brand-logo">L</div>
            <div>
              <h2>LEGO<span>Sync</span></h2>
              <small>COLLABORATIVE INSTRUCTION SYSTEM</small>
            </div>
          </div>
          <span
            className="badge"
            style={backendStatus ? { background: '#d1fae5', color: '#065f46' } : {}}
          >
            {backendStatus ? '● Online' : '● Offline'}
          </span>
        </header>

        <main className="lobby-container">
          {lobbyMode === null && (
            <div className="choice-stage">
              <div className="lobby-hero">
                <h1>LEGOSync</h1>
                <p>Choose how you want to start.</p>
              </div>

              <div className="choice-grid">
                <button
                  type="button"
                  className="choice-block"
                  onClick={() => {
                    setCreateError('')
                    setLobbyMode('create')
                  }}
                >
                  <span className="choice-icon">+</span>
                  <strong>Create</strong>
                  <small>Start a new room</small>
                </button>

                <button
                  type="button"
                  className="choice-block"
                  onClick={() => {
                    setJoinError('')
                    setLobbyMode('join')
                  }}
                >
                  <span className="choice-icon">→</span>
                  <strong>Join</strong>
                  <small>Enter a room code</small>
                </button>
              </div>
            </div>
          )}

          {lobbyMode === 'create' && (
            <section className="panel lobby-form-card">
              <button
                type="button"
                className="back-link"
                onClick={() => {
                  setCreateError('')
                  setLobbyMode(null)
                }}
              >
                ← Back
              </button>
              <h2>Create a Room</h2>

              <form className="lobby-form" onSubmit={handleCreateRoom}>
                <label>
                  Your Name
                  <input
                    type="text"
                    placeholder="e.g. Demetris"
                    maxLength={30}
                    autoFocus
                    value={createName}
                    onChange={e => setCreateName(e.target.value)}
                  />
                </label>

                <label>
                  LEGO Set
                  <select value={createSetId} onChange={e => setCreateSetId(e.target.value)}>
                    {availableSets.length === 0 && <option value="10334">10334 · Retro Radio</option>}
                    {availableSets.map(set => (
                      <option key={set.setId} value={set.setId}>
                        {set.setId} · {set.name}
                      </option>
                    ))}
                  </select>
                </label>

                <label>
                  Builders
                  <select
                    value={createBuilders}
                    onChange={e => setCreateBuilders(Number(e.target.value))}
                  >
                    {[1, 2, 3, 4, 5].map(n => (
                      <option key={n} value={n}>
                        {n} {n === 1 ? 'Builder' : 'Builders'}
                      </option>
                    ))}
                  </select>
                </label>

                {createError && <p className="viewer-error">{createError}</p>}

                <button type="submit" className="primary-button full-width" disabled={creating}>
                  {creating ? 'Creating...' : 'Create Room'}
                </button>
              </form>
            </section>
          )}

          {lobbyMode === 'join' && (
            <section className="panel lobby-form-card">
              <button
                type="button"
                className="back-link"
                onClick={() => {
                  setJoinError('')
                  setLobbyMode(null)
                }}
              >
                ← Back
              </button>
              <h2>Join a Room</h2>

              <form className="lobby-form" onSubmit={handleJoinRoom}>
                <label>
                  Room Code
                  <input
                    type="text"
                    value={joinCode}
                    maxLength={4}
                    inputMode="numeric"
                    placeholder="1234"
                    autoFocus
                    className="code-input"
                    onChange={e => setJoinCode(e.target.value.replace(/\D/g, ''))}
                  />
                </label>

                <label>
                  Your Name
                  <input
                    type="text"
                    value={joinName}
                    maxLength={30}
                    placeholder="e.g. Nick"
                    onChange={e => setJoinName(e.target.value)}
                  />
                </label>

                {joinError && <p className="viewer-error">{joinError}</p>}

                <button type="submit" className="primary-button full-width" disabled={joining}>
                  {joining ? 'Joining...' : 'Join Room'}
                </button>
              </form>
            </section>
          )}
        </main>
      </div>
    )
  }

  // =========================================================================
  // UNIFIED ROOM WORKSPACE
  // - Players see ONLY: Building Instructions + their own Step Progress
  // - Room Creator sees: Building Instructions + General Room Dashboard
  // =========================================================================
  const isHost = session.isHost
  const activeView = isHost ? hostTab : 'instructions'

  return (
    <div className="app">
      <aside className="sidebar">
        <div className="brand">
          <div className="brand-logo">L</div>
          <div>
            <h2>LEGO<span>Sync</span></h2>
            <small>{isHost ? 'ROOM HOST' : 'BUILDER SESSION'}</small>
          </div>
        </div>

        <div className="room-pill">
          <span>ROOM CODE</span>
          <strong>{session.roomCode}</strong>
          <small>
            Set {session.setId}
            {setMeta ? ` · ${setMeta.name}` : ''}
          </small>
        </div>

        <div className="nav-label">WORKSPACE</div>

        <button
          type="button"
          className={activeView === 'instructions' ? 'nav active' : 'nav'}
          onClick={() => setHostTab('instructions')}
        >
          ▣ &nbsp; Building Instructions
        </button>

        {isHost && (
          <button
            type="button"
            className={activeView === 'dashboard' ? 'nav active' : 'nav'}
            onClick={() => setHostTab('dashboard')}
          >
            ▦ &nbsp; Room Dashboard
            {currentRoom && (
              <span className="nav-count">
                {currentRoom.connected}/{currentRoom.totalBuilders}
              </span>
            )}
          </button>
        )}

        <div className="sidebar-spacer" />

        <button type="button" className="secondary-button leave-button" onClick={handleLeaveRoom}>
          ← Leave Room
        </button>

        <div className="sidebar-footer">
          <span
            className={`dot ${backendStatus ? 'dot-online' : ''}`}
            style={backendStatus ? { background: '#10b981' } : {}}
          />
          {backendStatus ? 'LEGOSYNC Online' : 'Backend offline'}
          <small>
            {backendStatus
              ? `TCP:${backendStatus.tcpPort} · UDP:${backendStatus.udpPort}`
              : 'LEGOSYNC · Version 1.0'}
          </small>
        </div>
      </aside>

      <main className="main">
        <header className="topbar">
          <span>
            Room {session.roomCode} / {activeView === 'dashboard' ? 'Room Dashboard (Host)' : 'Building Instructions'}
          </span>
          <span className="dev">
            {session.playerName} · SLOT {session.slot}/{session.totalBuilders}
            {isHost ? ' · HOST' : ''}
          </span>
        </header>

        <div className="content">
          {activeView === 'instructions' ? (
            <>
              <div className="heading">
                <div>
                  <span className="eyebrow">
                    SLOT {session.slot} OF {session.totalBuilders} · {session.playerName.toUpperCase()}
                  </span>
                  <h1>{session.role}</h1>
                  <p>
                    Assigned Steps {session.startStep}–{session.endStep}
                    {session.startPage && session.endPage
                      ? ` · Master Pages ${session.startPage}–${session.endPage}`
                      : ''}
                  </p>
                </div>
                <span className="badge" style={{ background: '#d1fae5', color: '#065f46' }}>
                  ● Connected · Room {session.roomCode}
                </span>
              </div>

              {/* Player's own step progress bar + Step Done reporter */}
              <section className="panel step-panel">
                <div className="step-panel-top">
                  <div>
                    <h3>Your Build Progress</h3>
                    <p>
                      Completed step <strong>{Math.max(0, myCurrentStep)}</strong> of{' '}
                      <strong>{session.endStep}</strong> ({myProgressPercent}%)
                    </p>
                  </div>
                  <form className="step-form" onSubmit={handleReportStep}>
                    <label className="step-label">
                      <span>Step #</span>
                      <input
                        type="number"
                        min={session.startStep}
                        max={session.endStep}
                        value={stepInput}
                        onChange={e => setStepInput(e.target.value)}
                      />
                    </label>
                    <button type="submit" className="primary-button">
                      Mark Step Done
                    </button>
                  </form>
                </div>

                <div className="progress-track progress-track-wide">
                  <div
                    className="progress-fill"
                    style={{ width: `${myProgressPercent}%` }}
                  />
                </div>

                {stepMessage && <p className="step-success">{stepMessage}</p>}
                {stepError && <p className="viewer-error">{stepError}</p>}
              </section>

              {/* Assigned PDF Instructions Viewer */}
              <section className="panel">
                <ManualViewer
                  key={`${session.setId}-${session.totalBuilders}-${session.slot}`}
                  setId={session.setId}
                  builders={session.totalBuilders}
                  slot={session.slot}
                />
              </section>
            </>
          ) : (
            /* HOST-ONLY ROOM DASHBOARD */
            <>
              <div className="heading">
                <div>
                  <span className="eyebrow">HOST CONTROL CENTER · ROOM {session.roomCode}</span>
                  <h1>Room Dashboard</h1>
                  <p>Manage PDF manuals, add or remove builders, and monitor everyone&apos;s live build progress.</p>
                </div>
                <button
                  type="button"
                  className="secondary-button"
                  onClick={() => setHostTab('instructions')}
                >
                  Open My Instructions →
                </button>
              </div>

              {/* Live Room Stats */}
              <div className="stats">
                <div className="stat">
                  <span>Room Code</span>
                  <strong className="code-stat">{session.roomCode}</strong>
                  <small>Share with builders to join</small>
                </div>
                <div className="stat">
                  <span>Builders Connected</span>
                  <strong>
                    {currentRoom ? `${currentRoom.connected} / ${currentRoom.totalBuilders}` : `1 / ${session.totalBuilders}`}
                  </strong>
                  <small>Active slots in this room</small>
                </div>
                <div className="stat">
                  <span>Active LEGO Set</span>
                  <strong>{session.setId}</strong>
                  <small>{setMeta ? setMeta.name : 'Selected build set'}</small>
                </div>
                <div className="stat">
                  <span>Custom PDF Attached</span>
                  <strong>{pdfInfo ? `${pdfInfo.totalPages} pgs` : 'Default'}</strong>
                  <small>{pdfName || `Using set ${session.setId} manual`}</small>
                </div>
              </div>

              {/* Builders Management: Add / Remove + Live Progress */}
              <section className="panel">
                <div className="panel-header-row">
                  <div>
                    <h3>Builders &amp; Live Progress</h3>
                    <p>Monitor each builder&apos;s progress, add builders manually, or remove builders to free slots.</p>
                  </div>
                  <span className="badge">
                    {currentRoom ? `${currentRoom.connected}/${currentRoom.totalBuilders} filled` : `1/${session.totalBuilders} filled`}
                  </span>
                </div>

                <div className="builder-list">
                  {Array.from({ length: session.totalBuilders }, (_, idx) => {
                    const slotNum = idx + 1
                    const builder = currentRoom?.builders.find(b => b.slot === slotNum)
                    const isSelf = slotNum === session.slot

                    if (!builder) {
                      return (
                        <div className="builder-row builder-row-empty" key={slotNum}>
                          <div className="builder-info">
                            <strong>Slot {slotNum} — Open</strong>
                            <small>Waiting for a builder to join Room {session.roomCode}</small>
                          </div>
                          <div className="progress-track">
                            <div className="progress-fill" style={{ width: '0%' }} />
                          </div>
                          <span className="badge">Empty</span>
                        </div>
                      )
                    }

                    return (
                      <div className="builder-row builder-row-host" key={slotNum}>
                        <div className="builder-info">
                          <strong>
                            {builder.playerName} {isSelf ? '(You · Host)' : ''}
                          </strong>
                          <small>
                            Slot {builder.slot} · {builder.role} · Step {Math.max(0, builder.currentStep)} of {builder.endStep}
                          </small>
                        </div>
                        <div className="progress-track">
                          <div
                            className="progress-fill"
                            style={{ width: `${builder.progressPercent}%` }}
                          />
                        </div>
                        <strong>{builder.progressPercent}%</strong>
                        {!isSelf ? (
                          <button
                            type="button"
                            className="remove-button"
                            onClick={() => handleRemoveBuilder(builder.slot)}
                          >
                            Remove
                          </button>
                        ) : (
                          <span className="badge">Host</span>
                        )}
                      </div>
                    )
                  })}
                </div>

                {/* Add Builder Control */}
                <form className="add-builder-form" onSubmit={handleAddBuilder}>
                  <input
                    type="text"
                    placeholder="Add builder by name (e.g. Maria)..."
                    maxLength={30}
                    value={newBuilderName}
                    disabled={currentRoom ? currentRoom.connected >= currentRoom.totalBuilders : false}
                    onChange={e => setNewBuilderName(e.target.value)}
                  />
                  <button
                    type="submit"
                    className="primary-button"
                    disabled={currentRoom ? currentRoom.connected >= currentRoom.totalBuilders : false}
                  >
                    + Add Builder
                  </button>
                </form>
                {builderActionError && <p className="viewer-error">{builderActionError}</p>}
              </section>

              {/* Host-only PDF Manual Management (Add / Remove PDF) */}
              <section className="panel">
                <h3>Room PDF Manual</h3>
                <p>Add a LEGO instruction PDF to inspect/preview pages, or remove it anytime.</p>

                <input
                  ref={inputRef}
                  type="file"
                  accept=".pdf,application/pdf"
                  hidden
                  onChange={event => {
                    handleFile(event.target.files[0])
                    event.target.value = ''
                  }}
                />

                {!pdfInfo && !loadingPdf && (
                  <div
                    className="upload"
                    onDragOver={event => event.preventDefault()}
                    onDrop={event => {
                      event.preventDefault()
                      handleFile(event.dataTransfer.files[0])
                    }}
                  >
                    <div className="upload-symbol">↑</div>
                    <h3>Drop a PDF here</h3>
                    <p>or select an instruction manual from your computer</p>
                    <button
                      type="button"
                      className="upload-button"
                      onClick={() => inputRef.current?.click()}
                    >
                      Add PDF
                    </button>
                    <small className="file-hint">PDF documents only</small>
                  </div>
                )}

                {loadingPdf && (
                  <div className="processing">
                    <div className="processing-spinner" />
                    <h3>Processing PDF</h3>
                    <p>Generating page thumbnails...</p>
                    <div className="progress-track">
                      <div
                        className="progress-fill"
                        style={{ width: `${pdfProgress}%` }}
                      />
                    </div>
                    <strong>{pdfProgress}%</strong>
                    <div style={{ marginTop: 14 }}>
                      <button type="button" className="remove-button" onClick={removePdf}>
                        Cancel / Remove PDF
                      </button>
                    </div>
                  </div>
                )}

                {pdfInfo && !loadingPdf && (
                  <div className="pdf-workspace">
                    <div className="pdf-file-header">
                      <div>
                        <strong>{pdfName}</strong>
                        <p>{pdfInfo.totalPages} pages · PDF attached</p>
                      </div>
                      <button type="button" className="remove-button" onClick={removePdf}>
                        Remove PDF
                      </button>
                    </div>

                    <div className="pdf-summary">
                      <div>
                        <span>Total pages</span>
                        <strong>{pdfInfo.totalPages}</strong>
                      </div>
                      <div>
                        <span>Selected pages</span>
                        <strong>{selectedPages}</strong>
                      </div>
                      <div>
                        <span>Status</span>
                        <strong className="success-text">Ready</strong>
                      </div>
                    </div>

                    <div className="range-section">
                      <div>
                        <h3>Page Range Preview</h3>
                        <p>Highlight the page range for reference.</p>
                      </div>
                      <div className="range-inputs">
                        <label>
                          Start page
                          <input
                            type="number"
                            min="1"
                            max={endPage}
                            value={startPage}
                            onChange={event => updateStart(event.target.value)}
                          />
                        </label>
                        <label>
                          End page
                          <input
                            type="number"
                            min={startPage}
                            max={pdfInfo.totalPages}
                            value={endPage}
                            onChange={event => updateEnd(event.target.value)}
                          />
                        </label>
                      </div>
                    </div>

                    <div className="thumbnail-heading">
                      <h3>PDF Pages</h3>
                      <span>{thumbnails.length} thumbnails</span>
                    </div>

                    <div className="thumbnail-grid">
                      {thumbnails.map(item => {
                        const selected =
                          item.pageNumber >= startPage &&
                          item.pageNumber <= endPage

                        return (
                          <button
                            type="button"
                            key={item.pageNumber}
                            className={`thumbnail-card ${selected ? 'selected' : ''}`}
                            onClick={() => {
                              setStartPage(item.pageNumber)
                              setEndPage(item.pageNumber)
                            }}
                          >
                            <img
                              src={item.thumbnail}
                              alt={`PDF page ${item.pageNumber}`}
                            />
                            <span>Page {item.pageNumber}</span>
                          </button>
                        )
                      })}
                    </div>
                  </div>
                )}

                {pdfError && <div className="upload-error">{pdfError}</div>}
              </section>
            </>
          )}
        </div>
      </main>
    </div>
  )
}
