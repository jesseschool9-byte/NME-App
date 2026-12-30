const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_shop_owner";
const BOB_UID = "bob_other_shop";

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
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

function validWorkspacePayload(uid, ts) {
  return {
    userId: uid,
    businessName: "North Main Equipment",
    businessPhone: "(530) 555-0199",
    businessEmail: "shop@northmain.example",
    businessAddress: "100 North Main St, Red Bluff, CA",
    defaultSalesTaxBps: 850,
    defaultAgTaxBps: 350,
    pricingMode: "TIERED_MARKUP",
    roundingStrategy: "EXACT_CENTS",
    deviceLabel: "Pixel Shop Tablet",
    inventoryCount: 12,
    customerCount: 4,
    invoiceCount: 5,
    paymentCount: 3,
    expenseCount: 2,
    lastSyncedAtMillis: Date.now(),
    createdAt: ts,
    updatedAt: ts,
  };
}

function validInventoryPayload(uid, ts) {
  return {
    userId: uid,
    localId: 1,
    name: "NGK Spark Plug",
    barcode: "008729514626",
    partNumber: "NGK-4626",
    binLocation: "A1",
    vendor: "Midwest Parts",
    category: "Ignition",
    notes: "",
    quantityOnHand: 10,
    minStockAlert: 3,
    purchaseCostCents: 285,
    actualSellingPriceCents: 570,
    priceOverridden: false,
    lastCostUpdateMillis: Date.now(),
    demoRecord: false,
    createdAt: ts,
    updatedAt: ts,
  };
}

function validBookkeeperReportPayload(uid, ts) {
  const start = Date.now() - 7 * 86400000;
  const end = Date.now();
  return {
    userId: uid,
    periodLabel: "Weekly",
    dateRangeLabel: "Dec 21, 2026 - Dec 27, 2026",
    startMillis: start,
    endExclusiveMillis: end,
    finalizedInvoiceCount: 4,
    partsRevenueCents: 45000,
    laborRevenueCents: 20000,
    otherRevenueCents: 2500,
    totalSalesRevenueCents: 67500,
    cogsCents: 28000,
    grossProfitCents: 39500,
    operatingExpensesCents: 5000,
    netProfitLossCents: 34500,
    salesTaxDueCents: 3250,
    cashToPullCents: 25000,
    checksToDepositCents: 12000,
    cardAndOtherCents: 33750,
    totalCollectedCents: 70750,
    unpaidReceivablesCents: 0,
    createdAt: ts,
    updatedAt: ts,
  };
}

test("Unauthenticated user cannot read or write any shop collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const ts = new Date(Date.now() - 1000);

  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("sync_meta").doc("workspace").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("inventory").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("sync_meta")
      .doc("workspace")
      .set(validWorkspacePayload(ALICE_UID, ts))
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("bookkeeper_reports")
      .doc("rep_1")
      .set(validBookkeeperReportPayload(ALICE_UID, ts))
  );
});

test("Authenticated owner: sync_meta workspace create, update, and shadow-field rejection", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const docRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("sync_meta")
    .doc("workspace");

  await assertSucceeds(docRef.set(validWorkspacePayload(ALICE_UID, created)));
  await assertSucceeds(docRef.get());

  // Valid partial update (preserves createdAt and userId)
  await assertSucceeds(
    docRef.update({
      inventoryCount: 15,
      lastSyncedAtMillis: Date.now(),
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject mutating immutable createdAt
  await assertFails(
    docRef.update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject ghost/shadow field
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("sync_meta")
      .doc("workspace_shadow")
      .set({
        ...validWorkspacePayload(ALICE_UID, created),
        isAdmin: true,
      })
  );

  // Reject future tampered timestamp
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("sync_meta")
      .doc("workspace_future")
      .set(validWorkspacePayload(ALICE_UID, new Date(Date.now() + 60000)))
  );
});

test("Authenticated owner: inventory, customers, invoices, lines, payments, expenses, and reports roundtrip", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const updated = new Date(Date.now() - 1000);

  // Inventory create & partial update
  const invRef = aliceDb.collection("users").doc(ALICE_UID).collection("inventory").doc("inv_1");
  await assertSucceeds(invRef.set(validInventoryPayload(ALICE_UID, created)));
  await assertSucceeds(
    invRef.update({
      quantityOnHand: 8,
      targetMarginOverrideBps: 4500,
      updatedAt: updated,
    })
  );
  // Reject extra @DocumentId 'id' key in body
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("inventory")
      .doc("inv_bad")
      .set({
        id: "inv_bad",
        ...validInventoryPayload(ALICE_UID, created),
      })
  );

  // Customer account with Agricultural profile
  const custRef = aliceDb.collection("users").doc(ALICE_UID).collection("customers").doc("cust_1");
  await assertSucceeds(
    custRef.set({
      userId: ALICE_UID,
      localId: 1,
      name: "Cottonwood Orchards",
      phone: "530-555-0188",
      address: "Red Bluff, CA",
      taxProfile: "AGRICULTURAL",
      exemptionCertRef: "CDTFA-230-D-11",
      notes: "Ag account",
      createdAtMillis: Date.now() - 20000,
      demoRecord: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Job Invoice create -> finalize -> void -> locked
  const jobRef = aliceDb.collection("users").doc(ALICE_UID).collection("invoices").doc("job_1");
  await assertSucceeds(
    jobRef.set({
      userId: ALICE_UID,
      localId: 1,
      jobNumber: "JOB-1005",
      invoiceNumber: "INV-2005",
      customerAccountId: 1,
      customerName: "Cottonwood Orchards",
      customerPhone: "530-555-0188",
      customerAddress: "Red Bluff, CA",
      equipmentMakeModel: "Kubota M7060",
      serialNumber: "KB-1",
      requestedWork: "Oil service",
      repairDescription: "Done",
      internalNotes: "Internal",
      jobStatus: "OPEN",
      invoiceState: "DRAFT",
      paymentStatus: "UNPAID",
      taxProfileType: "AGRICULTURAL",
      taxProfileLabel: "Ag Partial Exempt",
      taxExemptionCertRef: "CDTFA-230-D-11",
      taxRateBps: 350,
      subtotalCents: 20000,
      taxCents: 700,
      totalCents: 20700,
      totalCostCents: 12000,
      amountPaidCents: 0,
      createdAtMillis: Date.now() - 20000,
      demoRecord: false,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertSucceeds(
    jobRef.update({
      invoiceState: "VOIDED",
      updatedAt: updated,
    })
  );
  // Terminal state locking: VOIDED invoice cannot be mutated further
  await assertFails(
    jobRef.update({
      invoiceState: "FINALIZED",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Invoice line item
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("invoice_lines").doc("line_1").set({
      userId: ALICE_UID,
      localId: 1,
      invoiceId: 1,
      lineType: "PART_STOCK",
      inventoryItemId: 1,
      description: "NGK Spark Plug",
      partNumber: "NGK-4626",
      quantity: 2,
      unitPriceCents: 570,
      unitCostSnapshotCents: 285,
      taxable: true,
      backorder: false,
      stockDeducted: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Payment create & void update
  const payRef = aliceDb.collection("users").doc(ALICE_UID).collection("payments").doc("pay_1");
  await assertSucceeds(
    payRef.set({
      userId: ALICE_UID,
      localId: 1,
      invoiceId: 1,
      transactionId: "TXN-100",
      amountCents: 20700,
      method: "CASH",
      refund: false,
      voided: false,
      referenceNote: "Counter cash",
      paymentDateMillis: Date.now() - 5000,
      demoRecord: false,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertSucceeds(payRef.update({ voided: true, updatedAt: updated }));
  // Cannot mutate payment amount after creation
  await assertFails(payRef.update({ amountCents: 99999, updatedAt: new Date(Date.now() - 500) }));

  // Operating expense
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("expenses").doc("exp_1").set({
      userId: ALICE_UID,
      localId: 1,
      expenseDateMillis: Date.now() - 5000,
      category: "SHOP_SUPPLIES",
      amountCents: 4500,
      note: "Shop towels",
      demoRecord: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Published Bookkeeper Report
  const repRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("bookkeeper_reports")
    .doc("rep_2026_w52");
  await assertSucceeds(repRef.set(validBookkeeperReportPayload(ALICE_UID, created)));
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("bookkeeper_reports").get()
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("inventory").get()
  );
});

test("Multi-user isolation: Bob cannot read, list, or write Alice's shop data", async () => {
  const created = new Date(Date.now() - 10000);
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context
      .firestore()
      .collection("users")
      .doc(ALICE_UID)
      .collection("inventory")
      .doc("inv_1")
      .set(validInventoryPayload(ALICE_UID, created));
    await context
      .firestore()
      .collection("users")
      .doc(ALICE_UID)
      .collection("bookkeeper_reports")
      .doc("rep_1")
      .set(validBookkeeperReportPayload(ALICE_UID, created));
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("inventory").doc("inv_1").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("inventory").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("inventory")
      .doc("inv_1")
      .update({ quantityOnHand: 0, updatedAt: new Date(Date.now() - 1000) })
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("bookkeeper_reports").get()
  );
  // Spoofing userId inside own path also fails
  await assertFails(
    bobDb
      .collection("users")
      .doc(BOB_UID)
      .collection("inventory")
      .doc("inv_spoof")
      .set(validInventoryPayload(ALICE_UID, created))
  );
});
