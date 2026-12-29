import { WeeklyReportPage } from './weekly-report.page';
import { Routes } from '@angular/router';
import { authGuard, guestGuard } from './auth.guard';
import { FeedbackPage } from './feedback.page';
import { LoginPage } from './login.page';
import { TeamPage } from './team.page';
import { SignupPage } from './signup.page';

export const routes: Routes = [
  { path: '', redirectTo: 'feedback', pathMatch: 'full' },
  { path: 'login', component: LoginPage, canActivate: [guestGuard], title: 'Log in · Café Feedback Board' },
  { path: 'signup', component: SignupPage, canActivate: [guestGuard], title: 'Sign up · Café Feedback Board' },
  { path: 'feedback', component: FeedbackPage, canActivate: [authGuard], title: 'Feedback · Café Feedback Board' },
  { path: 'team', component: TeamPage, canActivate: [authGuard], title: 'Team · Café Feedback Board' },
  { path: 'reports/weekly', component: WeeklyReportPage, canActivate: [authGuard], title: 'Weekly report · Café Feedback Board' },
  { path: '**', redirectTo: 'feedback' },
];
