import { Routes } from '@angular/router';
import { adminGuard, authGuard } from './core/auth.guard';

export const routes: Routes = [
  { path: 'login', loadComponent: () => import('./pages/login.component').then(m => m.LoginComponent) },
  {
    path: '',
    loadComponent: () => import('./pages/dashboard.component').then(m => m.DashboardComponent),
    canActivate: [authGuard]
  },
  {
    path: 'customers',
    loadComponent: () => import('./pages/customers.component').then(m => m.CustomersComponent),
    canActivate: [authGuard]
  },
  {
    path: 'products',
    loadComponent: () => import('./pages/products.component').then(m => m.ProductsComponent),
    canActivate: [authGuard]
  },
  {
    path: 'orders',
    loadComponent: () => import('./pages/orders.component').then(m => m.OrdersComponent),
    canActivate: [authGuard]
  },
  {
    // Declared before orders/:id on purpose - Angular takes the first match, and "new" would
    // otherwise be swallowed as an order id.
    path: 'orders/new',
    loadComponent: () => import('./pages/order-new.component').then(m => m.OrderNewComponent),
    canActivate: [authGuard, adminGuard]
  },
  {
    path: 'orders/:id',
    loadComponent: () => import('./pages/order-detail.component').then(m => m.OrderDetailComponent),
    canActivate: [authGuard]
  },
  {
    path: 'analytics',
    loadComponent: () => import('./pages/analytics.component').then(m => m.AnalyticsComponent),
    canActivate: [authGuard]
  },
  { path: '**', redirectTo: '' }
];
