import { BrowserRouter, Route, Routes } from 'react-router-dom'
import { AuthProvider } from './auth/AuthProvider'
import { RequireAuth } from './auth/RequireAuth'
import { AppShell } from './components/layout/AppShell'
import { ChatPage } from './pages/Chat'
import { EvaluationsPage } from './pages/Evaluations'
import { HomePage } from './pages/Home'
import { LoginPage } from './pages/Login'
import { PersonalMealsPage } from './pages/PersonalMeals'
import { PublicMealsPage } from './pages/PublicMeals'
import { TracePage } from './pages/Trace'

function App() {
  return (
    <BrowserRouter>
      <AuthProvider>
        <Routes>
          <Route element={<AppShell />}>
            <Route path="/" element={<HomePage />} />
            <Route path="/login" element={<LoginPage />} />
            <Route path="/meals/public" element={<PublicMealsPage />} />
            <Route path="/admin/evaluations" element={<EvaluationsPage />} />
            <Route element={<RequireAuth />}>
              <Route path="/chat" element={<ChatPage />} />
              <Route path="/meals/personal" element={<PersonalMealsPage />} />
              <Route path="/admin/traces" element={<TracePage />} />
            </Route>
          </Route>
        </Routes>
      </AuthProvider>
    </BrowserRouter>
  )
}

export default App
