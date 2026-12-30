import { BrowserRouter as Router, Routes, Route, Navigate } from 'react-router-dom';
import ProtectedRoute from './ProtectedRoute';
import LoginOrRegister from './pages/LoginOrRegister';
import Home from './pages/Home';
import ResetPassword from './pages/ResetPassword';

function App() {
  return (
    <Router>
      <Routes>
        <Route path="/" element={<LoginOrRegister />} />
        <Route path="/reset-password" element={<ResetPassword />} />
        <Route 
              path="/home" 
              element={
                <ProtectedRoute>
                    <Home />
                </ProtectedRoute>
              } 
        />
        <Route path="*" element={<Navigate to="/" />} />
      </Routes>
    </Router>
  );
}

export default App;
