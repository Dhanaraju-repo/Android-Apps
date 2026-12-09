"use strict";

const test = require("node:test");
const assert = require("node:assert/strict");
const { createTenantPaymentFunctions } = require("../tenantPayments");

class CallableError extends Error {
  constructor(code, message) {
    super(message);
    this.code = code;
  }
}

function createFunctions(config) {
  const callable = (options, handler) =>
    typeof options === "function" ? options : handler;
  const admin = {
    app: () => ({ options: { projectId: "project-a" } }),
    firestore: { FieldValue: { serverTimestamp: () => "server-time" } }
  };
  const db = {
    collection(name) {
      return {
        doc(appId) {
          assert.equal(name, "tenant_auth_configs");
          return {
            get: async () => ({
              exists: Boolean(config),
              data: () => config
            })
          };
        }
      };
    }
  };
  const secret = { value: () => "test-only" };
  return createTenantPaymentFunctions({
    admin,
    db,
    onCall: callable,
    onRequest: callable,
    HttpsError: CallableError,
    razorpayKeyId: secret,
    razorpayKeySecret: secret,
    razorpayWebhookSecret: secret
  });
}

test("payment callables reject an authenticated user from a different tenant", async () => {
  const functions = createFunctions({
    internalAppTenantId: "app-a",
    firebaseProjectId: "project-a",
    firebaseAuthTenantId: "tenant-a"
  });

  await assert.rejects(
    functions.createRazorpayOrder({
      data: { appId: "app-a", planId: "annual" },
      auth: { uid: "uid-a", token: { firebase: { tenant: "tenant-b" } } }
    }),
    (error) => error.code === "permission-denied"
  );
});

test("payment callables fail closed when the app has no trusted tenant mapping", async () => {
  const functions = createFunctions(null);

  await assert.rejects(
    functions.getCurrentTenantEntitlement({
      data: { appId: "app-a" },
      auth: { uid: "uid-a", token: { firebase: { tenant: "tenant-a" } } }
    }),
    (error) => error.code === "permission-denied"
  );
});

test("tenant admin mutations require the authenticated tenant admin claim", async () => {
  const functions = createFunctions({
    internalAppTenantId: "app-a",
    firebaseProjectId: "project-a",
    firebaseAuthTenantId: "tenant-a"
  });

  await assert.rejects(
    functions.manageTenantSubscription({
      data: { appId: "app-a", targetUid: "uid-b", action: "GRANT" },
      auth: {
        uid: "uid-a",
        token: { firebase: { tenant: "tenant-a" }, admin: false }
      }
    }),
    (error) => error.code === "permission-denied"
  );
});
