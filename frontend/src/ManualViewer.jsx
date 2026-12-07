import { useEffect, useRef, useState } from 'react'
import { loadPdfFromUrl } from './pdf/pdfProcessor'
import { API_BASE } from './config'


export default function ManualViewer({ setId, builders, slot }) {
  const canvasRef = useRef(null)
  const [pdf, setPdf] = useState(null)
  const [pageNumber, setPageNumber] = useState(1)
  const [error, setError] = useState('')

  // 1) Load the sub-PDF (the parent remounts us with a new key when the selection changes)
  useEffect(() => {
    let cancelled = false
    let loaded = null
    const url = `${API_BASE}/api/manual?setId=${setId}&builders=${builders}&slot=${slot}`
    loadPdfFromUrl(url)
      .then(doc => {
        if (cancelled) {
          doc.destroy()
          return
        }
        loaded = doc
        setPdf(doc)
      })
      .catch(() => {
        if (!cancelled) setError('Could not load the manual from the server.')
      })

    return () => {
      cancelled = true
      if (loaded) loaded.destroy()
    }
  }, [setId, builders, slot])

  // 2) Draw the current page on the canvas
  useEffect(() => {
    if (!pdf) return
    let renderTask = null
    let cancelled = false

    pdf.getPage(pageNumber).then(page => {
      if (cancelled) return
      const viewport = page.getViewport({ scale: 1.4 })
      const canvas = canvasRef.current
      canvas.width = Math.ceil(viewport.width)
      canvas.height = Math.ceil(viewport.height)
      renderTask = page.render({
        canvasContext: canvas.getContext('2d'),
        viewport
      })
      renderTask.promise.catch(() => {})
    })

    return () => {
      cancelled = true
      if (renderTask) renderTask.cancel()
    }
  }, [pdf, pageNumber])

  if (error) return <p className="viewer-error">{error}</p>
  if (!pdf) return <p>Loading manual...</p>

  return (
    <div className="manual-viewer">
      <div className="manual-controls">
        <button
          className="secondary-button"
          disabled={pageNumber <= 1}
          onClick={() => setPageNumber(pageNumber - 1)}
        >
          ← Previous
        </button>
        <strong>Page {pageNumber} of {pdf.numPages}</strong>
        <button
          className="secondary-button"
          disabled={pageNumber >= pdf.numPages}
          onClick={() => setPageNumber(pageNumber + 1)}
        >
          Next →
        </button>
      </div>
      <canvas ref={canvasRef} className="manual-canvas" />
    </div>
  )
}
