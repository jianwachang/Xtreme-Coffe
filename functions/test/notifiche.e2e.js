/**
 * Prova completa delle notifiche con gli emulatori Firebase (nessun push reale, nessun dato di produzione):
 *   cd functions && npm run test:e2e        (richiede firebase-tools e Java)
 */
const test = require("node:test");
const assert = require("node:assert");
const { initializeApp } = require("firebase-admin/app");
const { getFirestore, FieldValue } = require("firebase-admin/firestore");

assert.ok(process.env.FIRESTORE_EMULATOR_HOST, "da eseguire solo con gli emulatori");
initializeApp({ projectId: process.env.GCLOUD_PROJECT });
const db = getFirestore();
const wait = (ms) => new Promise((r) => setTimeout(r, ms));

async function sent(n, timeout = 20000) {
  const end = Date.now() + timeout;
  let list = [];
  while (Date.now() < end) {
    list = (await db.collection("_sent").get()).docs.map((d) => d.data());
    if (list.length >= n) break;
    await wait(200);
  }
  await wait(1500);                                   // eventuali push di troppo
  return (await db.collection("_sent").get()).docs.map((d) => d.data());
}
async function clean() {
  await wait(500);
  for (const c of ["_sent", "events", "responses", "tokens"])
    for (const d of (await db.collection(c).get()).docs) await d.ref.delete();
  await db.doc("tokens/anna").set({ token: "tok-anna", lang: "it" });
  await db.doc("tokens/luca").set({ token: "tok-luca", lang: "it" });
  await db.doc("tokens/john").set({ token: "tok-john", lang: "en" });
  await db.doc("tokens/altro").set({ token: "tok-altro", lang: "it" });
}
const caffe = (x = {}) => ({
  launcherId: "anna", launcherName: "Anna", barName: "Bar Sport", minutes: 15,
  createdAt: Date.now(), mode: "CERCHIA", invitedIds: [], cancelled: false, ...x,
});
const invita = (ev, id) => db.doc("events/" + ev).update({ invitedIds: FieldValue.arrayUnion(id) });

test.beforeEach(clean);

test("lancio e poi invito: il push arriva solo all'invitato, con pallino", async () => {
  await db.doc("events/e1").set(caffe());
  await invita("e1", "luca");
  const s = await sent(1);
  assert.equal(s.length, 1);
  const m = s[0];
  assert.equal(m.token, "tok-luca");
  assert.match(m.notification.title, /Anna ti invita/);
  assert.equal(m.android.priority, "high");
  assert.equal(m.android.notification.channelId, "extreme_coffee_invites");
  assert.equal(m.android.notification.tag, "invite_e1");
  assert.equal(m.android.notification.notificationCount, 1);
  assert.ok(m.android.ttl > 0 && m.android.ttl <= 15 * 60000);
  assert.equal(m.data.nav_route, "invite/e1");
  assert.ok(Object.values(m.data).every((v) => typeof v === "string"));
});

test("due inviti diversi: due notifiche distinte (numero 2 sull'icona)", async () => {
  await db.doc("events/e1").set(caffe());
  await db.doc("events/e2").set(caffe({ launcherId: "john", launcherName: "John" }));
  await invita("e1", "luca"); await invita("e2", "luca");
  const s = await sent(2);
  assert.deepEqual(s.map((m) => m.android.notification.tag).sort(), ["invite_e1", "invite_e2"]);
});

test("un secondo invitato non fa suonare di nuovo il primo; lingua di ciascuno", async () => {
  await db.doc("events/e1").set(caffe());
  await invita("e1", "luca"); await sent(1);
  await invita("e1", "john");
  const s = await sent(2);
  assert.deepEqual(s.map((m) => m.token).sort(), ["tok-john", "tok-luca"]);
  assert.match(s.find((m) => m.token === "tok-john").notification.title, /invited you/);
});

test("invitati gia' presenti alla creazione; mai il lanciatore", async () => {
  await db.doc("events/e1").set(caffe({ invitedIds: ["luca", "anna"] }));
  const s = await sent(1);
  assert.deepEqual(s.map((m) => m.token), ["tok-luca"]);
});

test("niente push se scaduto, annullato, in amicizia o senza token", async () => {
  await db.doc("events/e1").set(caffe({ createdAt: Date.now() - 3600000, invitedIds: ["luca"] }));
  await db.doc("events/e2").set(caffe({ mode: "AMICIZIA", invitedIds: ["luca"] }));
  await db.doc("events/e3").set(caffe({ invitedIds: ["sconosciuto"] }));
  assert.equal((await sent(1, 4000)).length, 0);
});

test("chi ha bloccato chi lancia non riceve l'invito, gli altri si'", async () => {
  await db.doc("tokens/luca").update({ blocked: ["anna"] });
  await db.doc("events/e1").set(caffe({ invitedIds: ["luca", "john"] }));
  const s = await sent(1);
  assert.deepEqual(s.map((m) => m.token), ["tok-john"]);
  assert.equal(s[0].data.launcherId, "anna");
});

test("annullamento: avvisa gli invitati con un messaggio che toglie l'invito", async () => {
  await db.doc("events/e1").set(caffe({ invitedIds: ["luca"] })); await sent(1);
  await db.doc("events/e1").update({ cancelled: true });
  const s = await sent(2);
  const c = s.filter((m) => m.data.type === "cancelled");
  assert.equal(c.length, 1);
  assert.equal(c[0].token, "tok-luca");
  assert.equal(c[0].data.eventId, "e1");
  assert.equal(c[0].notification, undefined);
});

test("risposte: accetta, cambia in rifiuto automatico, distanza ignorata", async () => {
  await db.doc("events/e1").set(caffe());
  const r = db.doc("responses/e1_luca");
  await r.set({ eventId: "e1", launcherId: "anna", fromId: "luca", fromName: "Luca", status: "accepted" });
  let s = await sent(1);
  assert.equal(s[0].token, "tok-anna");
  assert.match(s[0].notification.title, /Luca sta arrivando/);
  assert.equal(s[0].data.nav_route, "launched/e1");
  await r.set({ distanceKm: 2 }, { merge: true });
  assert.equal((await sent(2, 3000)).length, 1);
  await r.set({ status: "declined", auto: true }, { merge: true });
  s = await sent(2);
  assert.equal(s.length, 2);
  assert.ok(s.some((m) => /non si è mosso/.test(m.notification.title)));
});

test("token morto rimosso, token valido mai cancellato per un messaggio respinto", async () => {
  await db.doc("tokens/luca").set({ token: "tok-morto" });
  await db.doc("tokens/john").set({ token: "tok-strano" });
  await db.doc("events/e1").set(caffe({ invitedIds: ["luca", "john"] }));
  await sent(2);
  assert.equal((await db.doc("tokens/luca").get()).exists, false);
  assert.equal((await db.doc("tokens/john").get()).exists, true);
});
