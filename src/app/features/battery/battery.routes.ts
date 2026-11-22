import { Routes } from '@angular/router';

export const BATTERY_ROUTES: Routes = [
    { path: '', loadComponent: () => import('./battery-overview.component').then(m => m.BatteryOverviewComponent) },
    { path: 'new-passport', loadComponent: () => import('./create-passport.component').then(m => m.CreatePassportComponent) },
    { path: 'products/:id', loadComponent: () => import('./product-detail.component').then(m => m.ProductDetailComponent) },
    { path: 'supply-chain', loadComponent: () => import('./supply-chain.component').then(m => m.SupplyChainComponent) },
    { path: 'network', loadComponent: () => import('./network.component').then(m => m.NetworkComponent) },
    { path: 'remote/:assetId', loadComponent: () => import('./remote-view.component').then(m => m.RemoteViewComponent) },
    { path: 'repurpose', loadComponent: () => import('./repurpose.component').then(m => m.RepurposeComponent) }
];
