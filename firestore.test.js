const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

test("Unauthenticated users cannot read or write sudoku_rankings", async () => {
  const db = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);

  await assertFails(db.collection("sudoku_rankings").where("totalScore", ">=", 0).get());
  await assertFails(
    db.collection("sudoku_rankings").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Anon",
      totalScore: 100,
      gamesWon: 1,
      easyWins: 1,
      mediumWins: 0,
      hardWins: 0,
      bestEasySeconds: 180,
      createdAt: now,
      updatedAt: now,
    })
  );
});

test("Signed-in player can create, update score, rename, and read leaderboard", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const updated = new Date(Date.now() - 1000);

  // Mirror SudokuRankingRepository create payload (no @DocumentId `id` field)
  await assertSucceeds(
    aliceDb.collection("sudoku_rankings").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      totalScore: 180,
      gamesWon: 1,
      easyWins: 1,
      mediumWins: 0,
      hardWins: 0,
      bestEasySeconds: 145,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Partial update adding Medium win and better score
  await assertSucceeds(
    aliceDb.collection("sudoku_rankings").doc(ALICE_UID).update({
      totalScore: 530,
      gamesWon: 2,
      mediumWins: 1,
      bestMediumSeconds: 310,
      updatedAt: updated,
    })
  );

  // Nickname update only
  await assertSucceeds(
    aliceDb.collection("sudoku_rankings").doc(ALICE_UID).update({
      displayName: "AliceZSME",
      updatedAt: updated,
    })
  );

  // Bob can read leaderboard with aligned query filter
  await assertSucceeds(
    bobDb
      .collection("sudoku_rankings")
      .where("totalScore", ">=", 0)
      .orderBy("totalScore", "desc")
      .limit(100)
      .get()
  );

  // Unfiltered list query without totalScore >= 0 fails
  await assertFails(bobDb.collection("sudoku_rankings").get());
});

test("Rejects cross-user tampering, score decrements, ghost fields, and bad win sums", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("sudoku_rankings").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      totalScore: 200,
      gamesWon: 1,
      easyWins: 1,
      mediumWins: 0,
      hardWins: 0,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Bob cannot update or delete Alice's entry
  await assertFails(
    bobDb.collection("sudoku_rankings").doc(ALICE_UID).update({
      displayName: "Hacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(bobDb.collection("sudoku_rankings").doc(ALICE_UID).delete());

  // Cannot decrease score
  await assertFails(
    aliceDb.collection("sudoku_rankings").doc(ALICE_UID).update({
      totalScore: 50,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Cannot mutate immutable createdAt
  await assertFails(
    aliceDb.collection("sudoku_rankings").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Cannot write future timestamp
  await assertFails(
    aliceDb.collection("sudoku_rankings").doc(ALICE_UID).update({
      displayName: "FutureAlice",
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Cannot inject ghost field or mismatch win sum on create
  await assertFails(
    bobDb.collection("sudoku_rankings").doc(BOB_UID).set({
      id: BOB_UID,
      userId: BOB_UID,
      displayName: "Bob",
      totalScore: 100,
      gamesWon: 1,
      easyWins: 1,
      mediumWins: 0,
      hardWins: 0,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertFails(
    bobDb.collection("sudoku_rankings").doc(BOB_UID).set({
      userId: BOB_UID,
      displayName: "Bob",
      totalScore: 100,
      gamesWon: 5,
      easyWins: 1,
      mediumWins: 0,
      hardWins: 0,
      createdAt: created,
      updatedAt: created,
    })
  );
});
