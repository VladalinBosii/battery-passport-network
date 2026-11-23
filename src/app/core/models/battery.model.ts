/** Battery Passport Network models, mirroring the Redline battery API. */

export type ProductKind = 'PASSPORT' | 'SOH_STREAM' | 'MATERIAL_DECLARATION';

export interface SupplyInputView {
    component: string;
    providerDid: string;
    assetId: string;
    quantity: number;
    lastVersion: number;
    lastSyncedAt?: string | null;
    lastError?: string | null;
}

export interface ProductSummary {
    /** DIDs of the partners the product is restricted to; empty means everyone in the dataspace. */
    audience?: string[];
    id: number;
    resourceId: string;
    kind: ProductKind;
    title: string;
    status: string;
    dataspaceId: number;
    publishedVersion: number;
    lastPublishedAt?: string | null;
    sohStreamResourceId?: string | null;
    batteryId?: string | null;
    totalKgCo2ePerUnit?: number;
    inputsComplete: boolean;
    inputs: SupplyInputView[];
}

export interface SohReading {
    timestamp: number;
    stateOfHealth: number;
    capacityAh: number;
    cycleCount: number;
    temperatureC: number;
    event?: string;
}

export interface ProductDetail extends ProductSummary {
    content: Record<string, any>;
    spec: Record<string, any>;
    computed: Record<string, any>;
    readings?: SohReading[];
    publicPassportUrl?: string;
}

export interface InputSpec {
    component: string;
    providerDid: string;
    assetId: string;
    quantity: number;
}

export interface DiscoveredProduct {
    assetId: string;
    kind: ProductKind;
    name?: string;
    description?: string;
    batteryId?: string;
    batteryCategory?: string;
    chemistry?: string;
    status?: string;
    sohAssetId?: string;
    accessLevel?: string;
    /** DATASPACE: every member with the required credentials; SELECTED_PARTNERS: only some partners. */
    visibility?: string;
    /** Whether this participant holds a contract agreement for the asset (requested on the Explore page). */
    accessGranted?: boolean;
    /** GRANTED, PENDING (negotiation running), DECLINED (provider's policy refused) or NONE. */
    accessState?: 'GRANTED' | 'PENDING' | 'DECLINED' | 'NONE';
    providerDid: string;
    providerName?: string;
    dataspace?: string;
}

/** Envelope returned by a provider's data API (fetched over the dataspace). */
export interface RemoteData {
    id?: string;
    kind?: ProductKind;
    version?: number;
    contentHash?: string;
    updatedAt?: number;
    content: Record<string, any>;
    latest?: SohReading | null;
    readings?: SohReading[];
}

export interface SyncResult {
    productId: number;
    changedInputs: string[];
    errors: string[];
    republished: boolean;
    productVersion: number;
}

export interface SourceRef {
    providerDid: string;
    passportAssetId: string;
    sohAssetId?: string;
}

export interface RepurposeRequest {
    dataspaceId: number;
    batteryId?: string;
    batteryModel?: string;
    manufacturingPlace?: string;
    ownProcessKgCo2ePerUnit?: number;
    expectedLifetimeCycles?: number;
    sources: SourceRef[];
    inputs?: InputSpec[];
    dismantling?: Record<string, any>;
    dryRun: boolean;
    audience?: string[];
}

export interface Partner {
    did: string;
    nickname?: string;
}

export interface RepurposeStep {
    name: string;
    status: 'OK' | 'FAILED' | 'REJECTED' | string;
    detail: string;
}

export interface RepurposeResult {
    accepted: boolean;
    created: boolean;
    productId?: number;
    passportResourceId?: string;
    problems: string[];
    warnings: string[];
    steps: RepurposeStep[];
    technical: Record<string, any>;
    links: Record<string, any>[];
}

export interface MaterialLine {
    material: string;
    massKg: number;
    recycledShare: number;
}

export interface SubstanceLine {
    name: string;
    casNumber?: string;
    concentrationPercent?: number;
    location?: string;
}
