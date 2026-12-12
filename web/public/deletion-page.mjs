import { initializeApp } from "https://www.gstatic.com/firebasejs/10.14.1/firebase-app.js";
import {
  getAuth,
  GoogleAuthProvider,
  signInWithPopup,
  signOut,
} from "https://www.gstatic.com/firebasejs/10.14.1/firebase-auth.js";
import {
  getFirestore,
  collection,
  doc,
  getDocs,
  limit,
  query,
  writeBatch,
  deleteDoc,
} from "https://www.gstatic.com/firebasejs/10.14.1/firebase-firestore.js";
import { firebaseConfig } from "./deletion-config.mjs";

const T = {
  en: {
    title: "Delete your SyncRow cloud account",
    intro:
      "Sign in with the Google account linked to a SyncRow profile. This permanently deletes that account's synced workouts, training plans, cloud profile and sign-in from SyncRow's cloud. Each profile has its own Google account, so repeat this for every profile you want removed.",
    local: "Data stored on your phone is not touched. Delete a profile inside the app to remove its local data.",
    signin: "Sign in with Google",
    signedin: "Signed in as",
    confirm: "I understand this cannot be undone",
    del: "Delete my cloud account",
    out: "Sign out",
    working: "Deleting… do not close this page.",
    done: "Done. Your cloud account and its data were deleted.",
    fail: "Deletion did not finish. Nothing else was changed; press the delete button again to retry.",
    recent: "For security Google asked you to sign in again. Press Sign in, then delete again.",
    cancelled: "Sign-in was cancelled.",
    lang: "Language",
  },
  fr: {
    title: "Supprimer ton compte cloud SyncRow",
    intro:
      "Connecte-toi avec le compte Google lié à un profil SyncRow. Cela supprime définitivement les entraînements, programmes, le profil cloud et la connexion de ce compte dans le cloud SyncRow. Chaque profil a son propre compte Google : répète l'opération pour chaque profil.",
    local: "Les données de ton téléphone ne sont pas modifiées. Supprime un profil dans l'application pour effacer ses données locales.",
    signin: "Se connecter avec Google",
    signedin: "Connecté en tant que",
    confirm: "Je comprends que c'est irréversible",
    del: "Supprimer mon compte cloud",
    out: "Se déconnecter",
    working: "Suppression en cours… ne ferme pas cette page.",
    done: "Terminé. Ton compte cloud et ses données ont été supprimés.",
    fail: "La suppression n'est pas terminée. Rien d'autre n'a changé ; appuie à nouveau sur supprimer pour réessayer.",
    recent: "Par sécurité, Google demande une nouvelle connexion. Connecte-toi puis recommence.",
    cancelled: "Connexion annulée.",
    lang: "Langue",
  },
  de: {
    title: "Dein SyncRow-Cloud-Konto löschen",
    intro:
      "Melde dich mit dem Google-Konto an, das mit einem SyncRow-Profil verknüpft ist. Dadurch werden die synchronisierten Workouts, Trainingspläne, das Cloud-Profil und die Anmeldung dieses Kontos dauerhaft aus der SyncRow-Cloud gelöscht. Jedes Profil hat ein eigenes Google-Konto; wiederhole das für jedes Profil.",
    local: "Daten auf deinem Telefon bleiben unberührt. Lösche ein Profil in der App, um dessen lokale Daten zu entfernen.",
    signin: "Mit Google anmelden",
    signedin: "Angemeldet als",
    confirm: "Ich verstehe, dass das nicht rückgängig gemacht werden kann",
    del: "Mein Cloud-Konto löschen",
    out: "Abmelden",
    working: "Wird gelöscht… schließe diese Seite nicht.",
    done: "Fertig. Dein Cloud-Konto und seine Daten wurden gelöscht.",
    fail: "Das Löschen wurde nicht abgeschlossen. Nichts sonst wurde geändert; drücke erneut auf Löschen.",
    recent: "Aus Sicherheitsgründen verlangt Google eine erneute Anmeldung. Melde dich an und lösche erneut.",
    cancelled: "Anmeldung abgebrochen.",
    lang: "Sprache",
  },
  es: {
    title: "Eliminar tu cuenta en la nube de SyncRow",
    intro:
      "Inicia sesión con la cuenta de Google vinculada a un perfil de SyncRow. Se eliminarán de forma permanente los entrenamientos, planes, el perfil en la nube y el inicio de sesión de esa cuenta. Cada perfil tiene su propia cuenta de Google; repite el proceso para cada perfil.",
    local: "Los datos de tu teléfono no se modifican. Elimina un perfil en la app para borrar sus datos locales.",
    signin: "Iniciar sesión con Google",
    signedin: "Sesión iniciada como",
    confirm: "Entiendo que no se puede deshacer",
    del: "Eliminar mi cuenta en la nube",
    out: "Cerrar sesión",
    working: "Eliminando… no cierres esta página.",
    done: "Listo. Tu cuenta en la nube y sus datos se eliminaron.",
    fail: "La eliminación no terminó. No se cambió nada más; pulsa eliminar de nuevo para reintentar.",
    recent: "Por seguridad Google pide iniciar sesión de nuevo. Inicia sesión y vuelve a eliminar.",
    cancelled: "Inicio de sesión cancelado.",
    lang: "Idioma",
  },
  it: {
    title: "Elimina il tuo account cloud SyncRow",
    intro:
      "Accedi con l'account Google collegato a un profilo SyncRow. Verranno eliminati definitivamente allenamenti, programmi, profilo cloud e accesso di quell'account. Ogni profilo ha il proprio account Google; ripeti l'operazione per ogni profilo.",
    local: "I dati sul telefono non vengono toccati. Elimina un profilo nell'app per rimuoverne i dati locali.",
    signin: "Accedi con Google",
    signedin: "Accesso effettuato come",
    confirm: "Capisco che non si può annullare",
    del: "Elimina il mio account cloud",
    out: "Esci",
    working: "Eliminazione in corso… non chiudere la pagina.",
    done: "Fatto. Il tuo account cloud e i suoi dati sono stati eliminati.",
    fail: "Eliminazione non completata. Nient'altro è cambiato; premi di nuovo elimina per riprovare.",
    recent: "Per sicurezza Google chiede un nuovo accesso. Accedi e riprova.",
    cancelled: "Accesso annullato.",
    lang: "Lingua",
  },
};

const app = initializeApp(firebaseConfig);
const auth = getAuth(app);
const db = getFirestore(app);
const $ = (id) => document.getElementById(id);
let lang = (navigator.language || "en").slice(0, 2);
if (!T[lang]) lang = "en";
const t = (k) => T[lang][k];

function render() {
  document.documentElement.lang = lang;
  document.querySelectorAll("[data-t]").forEach((e) => (e.textContent = t(e.dataset.t)));
  const u = auth.currentUser;
  $("account").textContent = u ? `${t("signedin")} ${u.email ?? ""}` : "";
  $("signin").hidden = !!u;
  $("authed").hidden = !u;
  $("delete").disabled = !$("confirm").checked;
}

function status(key) {
  $("status").textContent = key ? t(key) : "";
}

async function wipeCollection(ref) {
  for (;;) {
    const snap = await getDocs(query(ref, limit(400)));
    if (snap.empty) return;
    const batch = writeBatch(db);
    snap.docs.forEach((d) => batch.delete(d.ref));
    await batch.commit();
  }
}

// Documents first, the Auth user last, so a failed run can be retried while the user exists.
async function deleteAccount() {
  const user = auth.currentUser;
  if (!user) return;
  status("working");
  $("delete").disabled = true;
  try {
    const userRef = doc(db, "users", user.uid);
    await wipeCollection(collection(userRef, "workouts"));
    await wipeCollection(collection(userRef, "training_plans"));
    await deleteDoc(userRef);
    await user.delete();
    await signOut(auth);
    status("done");
  } catch (e) {
    console.error(e);
    status(e && e.code === "auth/requires-recent-login" ? "recent" : "fail");
    if (e && e.code === "auth/requires-recent-login") await signOut(auth);
  }
  render();
}

$("language").value = lang;
$("language").addEventListener("change", (e) => {
  lang = e.target.value;
  render();
});
$("confirm").addEventListener("change", render);
$("signin").addEventListener("click", async () => {
  status("");
  try {
    await signInWithPopup(auth, new GoogleAuthProvider());
  } catch (e) {
    status("cancelled");
  }
  render();
});
$("signout").addEventListener("click", async () => {
  await signOut(auth);
  status("");
  render();
});
$("delete").addEventListener("click", deleteAccount);
auth.onAuthStateChanged(render);
render();
