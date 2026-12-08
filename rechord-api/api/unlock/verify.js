import { handleUnlockEndpoint } from '../../lib/unlock.js';

export default async function handler(req, res) {
  await handleUnlockEndpoint(req, res, 'verify');
}
