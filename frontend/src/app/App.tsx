import { BrowserRouter, Route, Routes } from 'react-router-dom'

function HomePlaceholder() {
  return (
    <main className="flex min-h-screen items-center justify-center bg-[#F5F5F5] text-[#1F2937]">
      <h1 className="text-3xl font-bold tracking-tight text-[#F84464]">CinePulse</h1>
    </main>
  )
}

export function App() {
  return (
    <BrowserRouter>
      <Routes>
        <Route path="/" element={<HomePlaceholder />} />
      </Routes>
    </BrowserRouter>
  )
}

export default App
