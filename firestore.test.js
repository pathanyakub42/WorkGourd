const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ADMIN_EMAIL = "yakubpathanf@gmail.com";
const DEVICE_EMAIL = "unknown258056@gmail.com";
const ADMIN_UID = "admin_owner_uid";
const DEVICE_UID = "device_acct_uid";
const OTHER_UID = "stranger_uid";
const DEVICE_ID = "dev_abc12345";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validDevicePayload(ts) {
  return {
    deviceUid: DEVICE_UID,
    deviceEmail: DEVICE_EMAIL,
    adminEmail: ADMIN_EMAIL,
    deviceLabel: "Work Phone 01",
    androidVersion: "Android 14 (API 34)",
    ownerActive: true,
    adminActive: true,
    blockFactoryReset: true,
    lockWifi: true,
    blockChromeIncognito: true,
    blockUninstall: true,
    blockAirplaneMode: true,
    lockLocation: true,
    blockUnknownInstalls: true,
    lockUsbDebugging: false,
    lockAppControls: false,
    blockSafeBoot: true,
    blockAddAccounts: false,
    blockHotspot: false,
    blockUsbTransfer: false,
    blockDateTimeChange: true,
    blockScreenCapture: false,
    blockBluetooth: false,
    blockExternalStorage: false,
    lockAppOpenWithPin: false,
    batteryPercent: 85,
    shareLiveLocation: true,
    locationSharingActive: true,
    locationLat: 23.022505,
    locationLng: 72.571362,
    locationAccuracyM: 12.5,
    locationAddress: "Ahmedabad, Gujarat",
    locationUpdatedAt: ts,
    locationHistory: ["23.022505,72.571362,1700000000000"],
    lockedPackages: ["com.google.android.youtube", "com.instagram.android"],
    installedApps: ["com.google.android.youtube|YouTube", "com.whatsapp|WhatsApp"],
    newInstalledApps: [],
    remoteCommand: "NONE",
    commandNonce: 0,
    lastSyncSummary: "Policy active",
    createdAt: ts,
    updatedAt: ts,
    lastSeenAt: ts,
  };
}

function legacyDevicePayload(ts) {
  const full = validDevicePayload(ts);
  delete full.blockAirplaneMode;
  delete full.lockLocation;
  delete full.blockUnknownInstalls;
  delete full.lockUsbDebugging;
  delete full.lockAppControls;
  delete full.blockSafeBoot;
  delete full.blockAddAccounts;
  delete full.blockHotspot;
  delete full.blockUsbTransfer;
  delete full.blockDateTimeChange;
  delete full.blockScreenCapture;
  delete full.blockBluetooth;
  delete full.blockExternalStorage;
  delete full.lockAppOpenWithPin;
  delete full.batteryPercent;
  delete full.shareLiveLocation;
  delete full.locationSharingActive;
  delete full.locationLat;
  delete full.locationLng;
  delete full.locationAccuracyM;
  delete full.locationAddress;
  delete full.locationUpdatedAt;
  delete full.locationHistory;
  delete full.installedApps;
  delete full.newInstalledApps;
  return full;
}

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

function adminDb() {
  return testEnv
    .authenticatedContext(ADMIN_UID, {
      email: ADMIN_EMAIL,
      email_verified: true,
    })
    .firestore();
}

function deviceDb(uid = DEVICE_UID, verified = true) {
  return testEnv
    .authenticatedContext(uid, {
      email: DEVICE_EMAIL,
      email_verified: verified,
    })
    .firestore();
}

test("Unauthenticated and unknown accounts cannot read or write managed_devices", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  const stranger = testEnv
    .authenticatedContext(OTHER_UID, {
      email: "stranger@gmail.com",
      email_verified: true,
    })
    .firestore();
  const past = new Date(Date.now() - 2000);

  await assertFails(unauth.collection("managed_devices").doc(DEVICE_ID).get());
  await assertFails(
    unauth.collection("managed_devices").doc(DEVICE_ID).set(validDevicePayload(past))
  );
  await assertFails(
    stranger.collection("managed_devices").where("adminEmail", "==", ADMIN_EMAIL).get()
  );
  await assertFails(
    stranger.collection("managed_devices").doc(DEVICE_ID).set(validDevicePayload(past))
  );
});

test("Email spoofing test: unverified admin email is rejected", async () => {
  const spoofedAdmin = testEnv
    .authenticatedContext("spoof_uid", {
      email: ADMIN_EMAIL,
      email_verified: false,
    })
    .firestore();

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const past = new Date(Date.now() - 5000);
    await ctx.firestore().collection("managed_devices").doc(DEVICE_ID).set(validDevicePayload(past));
  });

  await assertFails(spoofedAdmin.collection("managed_devices").doc(DEVICE_ID).get());
  await assertFails(
    spoofedAdmin.collection("managed_devices").where("adminEmail", "==", ADMIN_EMAIL).get()
  );
  await assertFails(
    spoofedAdmin.collection("managed_devices").doc(DEVICE_ID).update({
      remoteCommand: "RELEASE_OWNER",
      commandNonce: 1,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Managed device can enroll itself and report status, but cannot modify policy or dispatch commands", async () => {
  const past = new Date(Date.now() - 5000);
  const dev = deviceDb();

  // First-time enrollment check: reading non-existent doc succeeds (resource == null)
  await assertSucceeds(dev.collection("managed_devices").doc(DEVICE_ID).get());

  // Valid enrollment (NO @DocumentId `id` field)
  await assertSucceeds(
    dev.collection("managed_devices").doc(DEVICE_ID).set(validDevicePayload(past))
  );

  // Reject enrollment with extra `id` field (shadow field / @DocumentId conflict)
  await assertFails(
    dev.collection("managed_devices").doc("dev_with_id").set({
      ...validDevicePayload(past),
      id: "dev_with_id",
    })
  );

  // Reject enrollment with pre-injected command
  await assertFails(
    dev.collection("managed_devices").doc("dev_bad_cmd").set({
      ...validDevicePayload(past),
      remoteCommand: "RELEASE_OWNER",
    })
  );

  // Device can update its own telemetry, installedApps list, and clear remoteCommand to NONE
  await assertSucceeds(
    dev.collection("managed_devices").doc(DEVICE_ID).update({
      ownerActive: true,
      adminActive: true,
      installedApps: ["com.whatsapp|WhatsApp", "com.phonepe.app|PhonePe"],
      remoteCommand: "NONE",
      lastSyncSummary: "14 apps locked",
      lastSeenAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Device CANNOT weaken policy locks, toggle USB debugging lock, or inject commands
  await assertFails(
    dev.collection("managed_devices").doc(DEVICE_ID).update({
      blockFactoryReset: false,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    dev.collection("managed_devices").doc(DEVICE_ID).update({
      lockUsbDebugging: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    dev.collection("managed_devices").doc(DEVICE_ID).update({
      lockAppControls: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  // Device can report valid live location updates, route history, and new app alerts
  await assertSucceeds(
    dev.collection("managed_devices").doc(DEVICE_ID).update({
      locationSharingActive: true,
      locationLat: 23.0301,
      locationLng: 72.5802,
      locationAccuracyM: 9.0,
      locationAddress: "Navrangpura, Ahmedabad",
      locationHistory: ["23.022505,72.571362,1700000000000", "23.030100,72.580200,1700000300000"],
      newInstalledApps: ["com.example.game|New Game"],
      locationUpdatedAt: new Date(Date.now() - 500),
      lastSeenAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );
  // Device CANNOT toggle screenshot, Bluetooth, or external storage locks
  await assertFails(
    dev.collection("managed_devices").doc(DEVICE_ID).update({
      blockScreenCapture: true,
      updatedAt: new Date(Date.now() - 400),
    })
  );
  await assertFails(
    dev.collection("managed_devices").doc(DEVICE_ID).update({
      blockBluetooth: true,
      updatedAt: new Date(Date.now() - 400),
    })
  );
  await assertFails(
    dev.collection("managed_devices").doc(DEVICE_ID).update({
      blockExternalStorage: true,
      updatedAt: new Date(Date.now() - 400),
    })
  );
  await assertFails(
    dev.collection("managed_devices").doc(DEVICE_ID).update({
      lockAppOpenWithPin: true,
      updatedAt: new Date(Date.now() - 400),
    })
  );
  // Device CANNOT toggle admin's shareLiveLocation or write out-of-range coordinates
  await assertFails(
    dev.collection("managed_devices").doc(DEVICE_ID).update({
      shareLiveLocation: false,
      updatedAt: new Date(Date.now() - 400),
    })
  );
  await assertFails(
    dev.collection("managed_devices").doc(DEVICE_ID).update({
      locationLat: 999,
      updatedAt: new Date(Date.now() - 400),
    })
  );
  await assertFails(
    dev.collection("managed_devices").doc(DEVICE_ID).update({
      remoteCommand: "RELEASE_OWNER",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Device CANNOT list all devices
  await assertFails(
    dev.collection("managed_devices").where("adminEmail", "==", ADMIN_EMAIL).get()
  );

  // Device CANNOT delete its own record
  await assertFails(dev.collection("managed_devices").doc(DEVICE_ID).delete());
});

test("Verified admin can list filtered devices, update policy, dispatch commands, and delete records", async () => {
  const past = new Date(Date.now() - 10000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("managed_devices").doc(DEVICE_ID).set(validDevicePayload(past));
  });

  const admin = adminDb();

  // Filtered query matching Kotlin repository succeeds
  await assertSucceeds(
    admin.collection("managed_devices").where("adminEmail", "==", ADMIN_EMAIL).get()
  );

  // Unfiltered list fails (rules are not filters)
  await assertFails(admin.collection("managed_devices").get());

  // Admin can update all new system toggles including lockUsbDebugging and REFRESH_APPS
  await assertSucceeds(
    admin.collection("managed_devices").doc(DEVICE_ID).update({
      lockWifi: false,
      blockFactoryReset: true,
      blockAirplaneMode: true,
      lockLocation: true,
      blockUnknownInstalls: true,
      lockUsbDebugging: true,
      lockAppControls: true,
      blockSafeBoot: true,
      blockAddAccounts: true,
      blockHotspot: true,
      blockUsbTransfer: true,
      blockDateTimeChange: true,
      blockScreenCapture: true,
      blockBluetooth: true,
      blockExternalStorage: true,
      lockAppOpenWithPin: true,
      locationHistory: [],
      newInstalledApps: [],
      lockedPackages: ["com.google.android.youtube", "com.whatsapp", "com.phonepe.app"],
      remoteCommand: "APPLY",
      commandNonce: 1,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertSucceeds(
    admin.collection("managed_devices").doc(DEVICE_ID).update({
      remoteCommand: "REFRESH_APPS",
      commandNonce: 2,
      updatedAt: new Date(Date.now() - 900),
    })
  );
  await assertSucceeds(
    admin.collection("managed_devices").doc(DEVICE_ID).update({
      remoteCommand: "REBOOT",
      commandNonce: 3,
      updatedAt: new Date(Date.now() - 800),
    })
  );
  await assertSucceeds(
    admin.collection("managed_devices").doc(DEVICE_ID).update({
      shareLiveLocation: false,
      remoteCommand: "REFRESH_LOCATION",
      commandNonce: 4,
      updatedAt: new Date(Date.now() - 700),
    })
  );

  // Admin cannot tamper with immutable createdAt
  await assertFails(
    admin.collection("managed_devices").doc(DEVICE_ID).update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Admin cannot write tampered future timestamp
  await assertFails(
    admin.collection("managed_devices").doc(DEVICE_ID).update({
      remoteCommand: "LOCK_SCREEN",
      commandNonce: 3,
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Admin can delete device record
  await assertSucceeds(admin.collection("managed_devices").doc(DEVICE_ID).delete());
});

test("Backward compatibility: existing 18-field enrolled docs remain updatable by device and admin", async () => {
  const past = new Date(Date.now() - 10000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("managed_devices").doc("dev_legacy01").set(legacyDevicePayload(past));
  });

  const dev = deviceDb();
  const admin = adminDb();

  await assertSucceeds(
    dev.collection("managed_devices").doc("dev_legacy01").update({
      installedApps: ["com.whatsapp|WhatsApp"],
      lastSyncSummary: "Upgraded check-in",
      lastSeenAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertSucceeds(
    admin.collection("managed_devices").doc("dev_legacy01").update({
      lockUsbDebugging: false,
      blockAirplaneMode: true,
      remoteCommand: "APPLY",
      commandNonce: 1,
      updatedAt: new Date(Date.now() - 800),
    })
  );
});

test("Another UID using the same managed device email cannot read or hijack enrolled device", async () => {
  const past = new Date(Date.now() - 10000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("managed_devices").doc(DEVICE_ID).set(validDevicePayload(past));
  });

  const otherSession = deviceDb("other_uid_999", true);
  await assertFails(otherSession.collection("managed_devices").doc(DEVICE_ID).get());
  await assertFails(
    otherSession.collection("managed_devices").doc(DEVICE_ID).update({
      lastSyncSummary: "Hijacked",
      lastSeenAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );
});
