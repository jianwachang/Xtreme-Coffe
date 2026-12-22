// Solo per i test: al posto di inviare davvero i push li registra su Firestore (emulatore), collection "_sent".
const Module = require("module");
const load = Module._load;
Module._load = function (name, ...rest) {
  const real = load.call(this, name, ...rest);
  if (name !== "firebase-admin/messaging") return real;
  const save = async (m) => {
    await require("firebase-admin/firestore").getFirestore().collection("_sent").add(JSON.parse(JSON.stringify(m)));
    if (m.token === "tok-morto") return { success: false, error: { code: "messaging/registration-token-not-registered" } };
    if (m.token === "tok-strano") return { success: false, error: { code: "messaging/invalid-argument" } };
    return { success: true };
  };
  const all = async (msgs) => ({ responses: await Promise.all(msgs.map(save)) });
  return {
    ...real,
    getMessaging: () => ({
      send: save,
      sendEach: all,
      sendEachForMulticast: ({ tokens, ...m }) => all(tokens.map((token) => ({ ...m, token }))),
    }),
  };
};
