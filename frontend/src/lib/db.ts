import { openDB, type IDBPDatabase } from "idb";

let connection: Promise<IDBPDatabase> | null = null;

/** The app's one IndexedDB database. The connection is shared and reopened if the browser drops it. */
export function openDb(): Promise<IDBPDatabase> {
  if (connection) return connection;
  const forget = () => {
    connection = null;
  };
  connection = openDB("hunarsetu", 1, {
    upgrade(db) {
      db.createObjectStore("session");
      db.createObjectStore("outbox", { keyPath: "id" }).createIndex("byOwner", "ownerUserId");
      db.createObjectStore("photos", { keyPath: "key" });
    },
    // A newer version of the app, or a delete, is waiting for this connection.
    blocking(_current, _blocked, event) {
      (event.target as IDBDatabase).close();
      forget();
    },
    terminated: forget,
  });
  connection.catch(forget);
  return connection;
}
