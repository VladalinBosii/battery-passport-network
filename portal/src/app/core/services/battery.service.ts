import { Injectable, inject } from '@angular/core';
import { HttpBackend, HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { Observable, firstValueFrom, throwError } from 'rxjs';
import { catchError } from 'rxjs/operators';
import { ConfigService } from './config.service';
import { AuthService } from './auth.service';
import {
    Partner,
    DiscoveredProduct, InputSpec, ProductDetail, ProductKind, ProductSummary, RemoteData,
    RepurposeRequest, RepurposeResult, SyncResult
} from '../models/battery.model';

/**
 * Client for the Redline battery API. Every call is scoped to the currently selected participant.
 */
@Injectable({ providedIn: 'root' })
export class BatteryService {
    private http = inject(HttpClient);
    /** Bypasses the interceptors; used for the public passport API on the data plane. */
    private publicHttp = new HttpClient(inject(HttpBackend));
    private configService = inject(ConfigService);
    private authService = inject(AuthService);

    private get base(): string {
        const user = this.authService.getRedlineUser();
        if (!user) {
            throw new Error('No participant selected');
        }
        const apiUrl = this.configService.config?.apiUrl || 'http://localhost:3001/api/ui';
        return `${apiUrl}/service-providers/${user.providerId}/tenants/${user.tenantId}/participants/${user.participantId}/battery`;
    }

    /** Public passport page data: no login, served by the data plane (QR code target). */
    private get publicBase(): string {
        return this.configService.config?.publicPassportUrl || 'http://dp.localhost/passport/api/passport/passports';
    }

    publicPassportUrl(resourceId: string): string {
        return `${this.publicBase}/${encodeURIComponent(resourceId)}/public`;
    }

    /** Public register of all battery passports (identification only), served by the data plane without login. */
    getPublicRegister(): Observable<Record<string, any>[]> {
        return this.publicHttp.get<Record<string, any>[]>(this.publicBase).pipe(catchError(this.handleError));
    }

    /** Link printed in the QR code: the portal's public passport page. */
    publicPageUrl(resourceId: string): string {
        return new URL(`p/${encodeURIComponent(resourceId)}`, document.baseURI).toString();
    }

    getPublicPassport(resourceId: string): Observable<Record<string, any>> {
        return this.publicHttp.get<Record<string, any>>(this.publicPassportUrl(resourceId)).pipe(catchError(this.handleError));
    }

    listProducts(kind?: ProductKind): Observable<ProductSummary[]> {
        const params = kind ? new HttpParams().set('kind', kind) : undefined;
        return this.http.get<ProductSummary[]>(`${this.base}/products`, { params }).pipe(catchError(this.handleError));
    }

    getProduct(id: number, readings = 200): Observable<ProductDetail> {
        return this.http.get<ProductDetail>(`${this.base}/products/${id}`, { params: { readings } }).pipe(catchError(this.handleError));
    }

    createDeclaration(dataspaceId: number, spec: Record<string, any>, inputs: InputSpec[]): Observable<ProductSummary> {
        return this.http.post<ProductSummary>(`${this.base}/declarations`, { dataspaceId, spec, inputs }).pipe(catchError(this.handleError));
    }

    createPassport(dataspaceId: number, spec: Record<string, any>, inputs: InputSpec[], withSohStream = true): Observable<ProductSummary> {
        return this.http.post<ProductSummary>(`${this.base}/passports`, { dataspaceId, spec, inputs, withSohStream }).pipe(catchError(this.handleError));
    }

    updateSpec(id: number, changes: Record<string, any>): Observable<ProductSummary> {
        return this.http.put<ProductSummary>(`${this.base}/products/${id}/spec`, changes).pipe(catchError(this.handleError));
    }

    addInput(id: number, input: InputSpec): Observable<ProductSummary & { sync: SyncResult }> {
        return this.http.post<ProductSummary & { sync: SyncResult }>(`${this.base}/products/${id}/inputs`, input).pipe(catchError(this.handleError));
    }

    sync(id: number): Observable<ProductSummary & { sync: SyncResult }> {
        return this.http.post<ProductSummary & { sync: SyncResult }>(`${this.base}/products/${id}/sync`, {}).pipe(catchError(this.handleError));
    }

    partners(dataspaceId: number): Observable<Partner[]> {
        return this.http.get<Partner[]>(`${this.base}/partners`, { params: { dataspaceId } }).pipe(catchError(this.handleError));
    }

    /** Starts a contract negotiation for a partner's data product (same as Request Access on the Explore page). */
    requestAccess(providerDid: string, assetId: string): Observable<{ negotiationId: string; state: string }> {
        return this.http.post<{ negotiationId: string; state: string }>(`${this.base}/access-requests`, { providerDid, assetId })
            .pipe(catchError(this.handleError));
    }

    accessRequestState(negotiationId: string): Observable<{ negotiationId: string; state: string }> {
        return this.http.get<{ negotiationId: string; state: string }>(`${this.base}/access-requests/${encodeURIComponent(negotiationId)}`)
            .pipe(catchError(this.handleError));
    }

    /**
     * Requests access and waits for the provider's answer. Resolves with FINALIZED (granted), TERMINATED (declined)
     * or the last state when the wait ends (the negotiation keeps running in the background).
     */
    async requestAccessAndWait(providerDid: string, assetId: string, timeoutMs = 120_000): Promise<string> {
        const { negotiationId } = await firstValueFrom(this.requestAccess(providerDid, assetId));
        const deadline = Date.now() + timeoutMs;
        let state = 'REQUESTED';
        while (Date.now() < deadline) {
            await new Promise(r => setTimeout(r, 2000));
            state = (await firstValueFrom(this.accessRequestState(negotiationId))).state;
            if (state === 'FINALIZED' || state === 'TERMINATED') break;
        }
        return state;
    }

    discover(kind?: ProductKind): Observable<DiscoveredProduct[]> {
        const params = kind ? new HttpParams().set('kind', kind) : undefined;
        return this.http.get<DiscoveredProduct[]>(`${this.base}/discover`, { params }).pipe(catchError(this.handleError));
    }

    /** Fetches a partner's data product over the dataspace (contract + transfer handled by Redline). */
    fetchRemote(assetId: string, providerDid: string, since?: number, limit?: number): Observable<RemoteData> {
        let params = new HttpParams().set('providerDid', providerDid);
        if (since !== undefined) params = params.set('since', since);
        if (limit !== undefined) params = params.set('limit', limit);
        return this.http.get<RemoteData>(`${this.base}/remote/${encodeURIComponent(assetId)}`, { params }).pipe(catchError(this.handleError));
    }

    repurpose(request: RepurposeRequest): Observable<RepurposeResult> {
        return this.http.post<RepurposeResult>(`${this.base}/repurpose`, request).pipe(catchError(this.handleError));
    }

    private handleError(error: HttpErrorResponse): Observable<never> {
        const message = error.error?.message || error.message || 'Request failed';
        return throwError(() => new Error(message));
    }
}
