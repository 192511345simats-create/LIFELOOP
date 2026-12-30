import React from 'react';
import { Routes, Route, Navigate } from 'react-router-dom';
import { AppLayout } from './components/layout/AppLayout';
import { HomePage } from './pages/HomePage';
import { AssistantPage } from './pages/AssistantPage';
import { MemoryPage } from './pages/MemoryPage';
import { DocumentsPage } from './pages/DocumentsPage';
import { VaultPage } from './pages/VaultPage';
import { MoneyPage } from './pages/MoneyPage';
import { ImportantDaysPage } from './pages/ImportantDaysPage';
import { RemindersPage } from './pages/RemindersPage';
import { HouseholdPage } from './pages/HouseholdPage';
import { FamilyPage } from './pages/FamilyPage';
import { SettingsPage } from './pages/SettingsPage';
import { LoginPage } from './pages/LoginPage';
import { RegisterPage } from './pages/RegisterPage';
import { useAuth } from './context/AuthContext';
import { VoiceAssistantProvider } from './context/VoiceAssistantContext';
import { LifeLoopLoader } from './components/brand/LifeLoopLogo';

function AppRoutes() {
  const { loading } = useAuth();

  if (loading) {
    return (
      <div className="min-h-screen flex items-center justify-center bg-lavender-50">
        <LifeLoopLoader label="Preparing LIFELOOP…" />
      </div>
    );
  }

  return (
    <Routes>
      <Route path="/login" element={<LoginPage />} />
      <Route path="/register" element={<RegisterPage />} />

      <Route element={<AppLayout />}>
        <Route path="/" element={<HomePage />} />
        <Route path="/assistant" element={<AssistantPage />} />
        <Route path="/memory" element={<MemoryPage />} />
        <Route path="/documents" element={<DocumentsPage />} />
        <Route path="/vault" element={<VaultPage />} />
        <Route path="/money" element={<MoneyPage />} />
        <Route path="/important-days" element={<ImportantDaysPage />} />
        <Route path="/reminders" element={<RemindersPage />} />
        <Route path="/household" element={<HouseholdPage />} />
        <Route path="/family" element={<FamilyPage />} />
        <Route path="/settings" element={<SettingsPage />} />
      </Route>

      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  );
}

export default function App() {
  return (
    <VoiceAssistantProvider>
      <AppRoutes />
    </VoiceAssistantProvider>
  );
}
