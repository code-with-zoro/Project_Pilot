import { randomUUID, createHash } from 'node:crypto';
import { setTimeout as wait } from 'node:timers/promises';
import assert from 'node:assert/strict';

const { PILOT_PORT, PILOT_ACCESS_TOKEN } = process.env;
assert(PILOT_PORT && PILOT_ACCESS_TOKEN, 'Set PILOT_PORT and PILOT_ACCESS_TOKEN');
const origin = new URL('http://localhost:' + PILOT_PORT).origin;
const api = origin + '/api/v1';
const bearer = { Authorization: 'Bearer ' + PILOT_ACCESS_TOKEN };

async function request(url, headers, body, method = body ? 'POST' : 'GET') {
    assert.equal(new URL(url).origin, origin, 'Unexpected webhook origin');
    const response = await fetch(url, {
        redirect: 'error', method, headers: { ...headers, 'Content-Type': 'application/json' },
        body: body ? JSON.stringify(body) : undefined,
        signal: AbortSignal.timeout(30000)
    });
    if (!response.ok) throw new Error(method + ' failed with HTTP ' + response.status);
    if (response.status !== 204) return response.json();
}

const project = await request(api + '/projects', bearer, { name: 'Mock extension ' + randomUUID() });
const projectUrl = api + '/projects/' + project.id;
try {
    const workspaceId = randomUUID();
    const { token } = await request(projectUrl + '/integrations', bearer, { workspaceId });
    const headers = { 'X-Integration-Token': token };
    const pair = { projectId: project.id, workspaceId };
    const { webhookUrl } = await request(api + '/integrations/handshake', headers, pair);
    await request(api + '/integrations/heartbeat', headers, pair);
    const content = 'class Sample {}';
    const event = {
        ...pair, eventId: randomUUID(), eventType: 'FILE_SAVED', timestamp: new Date().toISOString(),
        filePath: 'src/Sample.java', fileVersion: 1, language: 'java', content,
        contentHash: createHash('sha256').update(content).digest('hex'), referenceCoverage: 'PARTIAL'
    };
    const ack = await request(webhookUrl, headers, event);
    assert.equal(ack.outcome, 'QUEUED');
    const repeated = await request(webhookUrl, headers, event);
    assert.equal(repeated.outcome, 'DUPLICATE');
    assert.equal(repeated.receipt, ack.receipt);
    const [file] = await request(projectUrl + '/files', bearer);
    const snapshot = await request(api + '/files/' + file.id, bearer);
    assert.equal(snapshot.sourceText, content);
    let progress;
    for (let attempt = 0; attempt < 50; attempt++) {
        await wait(1000);
        progress = await request(api + '/code-events/' + ack.receipt, bearer);
        if (progress.dispatch === 'DELIVERED') break;
    }
    assert.equal(progress.dispatch, 'DELIVERED');
    assert.equal(progress.review, 'PENDING');
    console.log('Verified pairing, heartbeat, save, duplicate, snapshot and asynchronous delivery.');
} finally {
    await request(projectUrl, bearer, undefined, 'DELETE');
    console.log('Removed the temporary project.');
}
