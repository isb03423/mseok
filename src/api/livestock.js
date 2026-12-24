import { api } from './client.js';
import { getData } from './operations.js';

export async function loadArrivals(params, signal) {
    const result = await getData('/livestock/visits', params, signal);
    if (!Array.isArray(result?.items)) throw new Error('Invalid arrivals response');
    return result;
}

export const loadArrivalCertificate = (certificateId, signal) =>
    getData('/livestock/certificates/' + certificateId, {}, signal);

export const decideArrival = async (visitId, { decision, reason }) =>
    (await api.patch(`/livestock/visits/${visitId}/entry-decision`, { decision, reason })).data;
