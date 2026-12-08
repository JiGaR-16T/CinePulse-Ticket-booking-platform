import { BrowserRouter } from 'react-router-dom'
import { PushNotificationsBridge } from '../components/common/PushNotificationsBridge'
import { AppProviders } from './AppProviders'
import { AppRouter } from '../routes/AppRouter'

export function App() {
  return (
    <BrowserRouter>
      <AppProviders>
        <PushNotificationsBridge />
        <AppRouter />
      </AppProviders>
    </BrowserRouter>
  )
}

export default App
