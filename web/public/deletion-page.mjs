import { deletionConfig } from "./deletion-config.mjs";
import { validateConfig, readReceipt, prepareReceipt, clearReceipt, submitDeletion, checkStatus } from "./deletion-core.mjs";

const translations = {
  en: {
    title: "Delete your SyncRow account",
    description: "Sign in with the Google account linked to SyncRow, then confirm deletion. Make sure the displayed account is the one you want to delete.",
    warning: "This permanently deletes that Firebase identity and its SyncRow cloud records. It cannot be undone. Service logs, backups and previously collected analytics may have different retention periods; Strava activities are not deleted.",
    anonymous: "An anonymous account is tied to its device and cannot be recovered or deleted from this page. If you still have that device, use the app's account deletion feature when available; otherwise this page cannot authenticate that account.",
    local: "This page does not delete data stored on your devices or shared local profiles and plans. Manage those on each device.",
    privacy: "Keep this browser's site data until deletion is confirmed: it contains the private status receipt. Anyone with access to it can check the deletion status.",
    signIn: "Sign in with Google", signOut: "Sign out", delete: "Delete account", check: "Check deletion status",
    confirm: "I understand this permanently deletes the displayed account and its cloud records.",
    unavailable: "Account deletion is not configured or available on this site yet. No deletion request has been sent.",
    ready: "Sign in to continue.", signedIn: "Signed in as: ", waiting: "A previous deletion receipt is saved in this browser. Check its status or sign in to retry with the same account.",
    busy: "Please wait…", complete: "Deletion confirmed for the account and its SyncRow cloud records. Device data and third-party retention are not covered.",
    complete_signout_failed: "Deletion was confirmed, but local sign-out failed. Close this browser tab.",
    in_progress: "Deletion is in progress. Keep this browser's site data and check again later.",
    not_found: "No deletion was found for this receipt. If you initiated a request, sign in with the same account and retry; do not clear this browser's site data.",
    reauthenticate: "Authentication expired or was rejected. Sign in again and retry with the same account.",
    different_account: "This browser has a pending receipt for a different account. Sign in with the original account or check its status.",
    receipt_conflict: "A deletion is already associated with another receipt. This browser cannot track it with the current receipt.",
    receipt_invalid: "The saved receipt is invalid or belongs to another service configuration. No new deletion was sent; do not clear it while its status is unknown.",
    deletion_unknown: "Deletion was not confirmed. It may still be in progress. Keep this browser's site data, check status, and retry with the same account if needed.",
    status_unknown: "Status could not be checked. Keep this browser's site data and try again later.",
    error: "The operation could not be completed. No success is assumed. Keep this browser's site data and try again.",
  },
  fr: {
    title: "Supprimer ton compte SyncRow",
    description: "Connecte-toi avec le compte Google lié à SyncRow, puis confirme la suppression. Vérifie que le compte affiché est le bon.",
    warning: "Cette action supprime définitivement cette identité Firebase et ses données SyncRow dans le cloud. Elle est irréversible. Les journaux, sauvegardes et analyses déjà collectées peuvent avoir d'autres durées de conservation ; les activités Strava ne sont pas supprimées.",
    anonymous: "Un compte anonyme est lié à son appareil et ne peut pas être récupéré ou supprimé depuis cette page. Si tu as encore cet appareil, utilise la suppression de compte dans l'application lorsqu'elle sera disponible ; sinon cette page ne peut pas authentifier ce compte.",
    local: "Cette page ne supprime pas les données sur tes appareils ni les profils et programmes locaux partagés. Gère-les sur chaque appareil.",
    privacy: "Conserve les données de ce site dans ton navigateur jusqu'à confirmation : elles contiennent le reçu privé de suivi. Toute personne y ayant accès peut consulter le statut.",
    signIn: "Se connecter avec Google", signOut: "Se déconnecter", delete: "Supprimer le compte", check: "Vérifier le statut",
    confirm: "Je comprends que le compte affiché et ses données cloud seront définitivement supprimés.",
    unavailable: "La suppression de compte n'est pas encore configurée ou disponible sur ce site. Aucune demande n'a été envoyée.",
    ready: "Connecte-toi pour continuer.", signedIn: "Compte connecté : ", waiting: "Un reçu de suppression est enregistré dans ce navigateur. Vérifie son statut ou reconnecte-toi avec le même compte pour réessayer.",
    busy: "Patiente…", complete: "Suppression du compte et de ses données SyncRow dans le cloud confirmée. Les données sur les appareils et la conservation par des tiers ne sont pas couvertes.",
    complete_signout_failed: "La suppression est confirmée, mais la déconnexion locale a échoué. Ferme cet onglet.",
    in_progress: "La suppression est en cours. Conserve les données de ce site et vérifie plus tard.",
    not_found: "Aucune suppression trouvée pour ce reçu. Si tu as lancé une demande, reconnecte-toi avec le même compte et réessaie sans effacer les données du site.",
    reauthenticate: "L'authentification a expiré ou a été refusée. Reconnecte-toi et réessaie avec le même compte.",
    different_account: "Ce navigateur contient un reçu en attente pour un autre compte. Connecte-toi avec le compte d'origine ou vérifie son statut.",
    receipt_conflict: "Une suppression est déjà associée à un autre reçu. Ce navigateur ne peut pas la suivre avec le reçu actuel.",
    receipt_invalid: "Le reçu enregistré est invalide ou associé à une autre configuration. Aucune nouvelle demande n'a été envoyée ; ne l'efface pas tant que le statut est inconnu.",
    deletion_unknown: "La suppression n'est pas confirmée et peut être en cours. Conserve les données du site, vérifie le statut et réessaie avec le même compte si nécessaire.",
    status_unknown: "Impossible de vérifier le statut. Conserve les données du site et réessaie plus tard.",
    error: "L'opération a échoué ; aucun succès n'est présumé. Conserve les données du site et réessaie.",
  },
  de: {
    title: "Dein SyncRow-Konto löschen",
    description: "Melde dich mit dem mit SyncRow verknüpften Google-Konto an und bestätige die Löschung. Prüfe, ob das angezeigte Konto das richtige ist.",
    warning: "Damit werden diese Firebase-Identität und ihre SyncRow-Cloud-Daten unwiderruflich gelöscht. Für Protokolle, Sicherungen und bereits erhobene Analysedaten können andere Aufbewahrungsfristen gelten; Strava-Aktivitäten werden nicht gelöscht.",
    anonymous: "Ein anonymes Konto ist an sein Gerät gebunden und kann auf dieser Seite nicht wiederhergestellt oder gelöscht werden. Falls du das Gerät noch hast, nutze die Kontolöschung in der App, sobald sie verfügbar ist; andernfalls kann diese Seite das Konto nicht authentifizieren.",
    local: "Diese Seite löscht weder Daten auf deinen Geräten noch gemeinsam genutzte lokale Profile und Pläne. Verwalte sie auf jedem Gerät.",
    privacy: "Bewahre die Websitedaten dieses Browsers bis zur Bestätigung auf: Sie enthalten den privaten Statusbeleg. Wer darauf zugreifen kann, kann den Status prüfen.",
    signIn: "Mit Google anmelden", signOut: "Abmelden", delete: "Konto löschen", check: "Löschstatus prüfen",
    confirm: "Ich verstehe, dass das angezeigte Konto und seine Cloud-Daten unwiderruflich gelöscht werden.",
    unavailable: "Die Kontolöschung ist auf dieser Seite noch nicht eingerichtet oder verfügbar. Es wurde keine Anfrage gesendet.",
    ready: "Melde dich an, um fortzufahren.", signedIn: "Angemeldet als: ", waiting: "In diesem Browser ist ein Löschbeleg gespeichert. Prüfe den Status oder melde dich für einen erneuten Versuch mit demselben Konto an.",
    busy: "Bitte warte…", complete: "Die Löschung des Kontos und seiner SyncRow-Cloud-Daten ist bestätigt. Gerätedaten und die Aufbewahrung durch Dritte sind nicht enthalten.",
    complete_signout_failed: "Die Löschung ist bestätigt, aber die lokale Abmeldung ist fehlgeschlagen. Schließe diesen Tab.",
    in_progress: "Die Löschung läuft. Bewahre die Websitedaten auf und prüfe später erneut.",
    not_found: "Zu diesem Beleg wurde keine Löschung gefunden. Falls du eine Anfrage gestartet hast, melde dich mit demselben Konto an und versuche es erneut. Lösche die Websitedaten nicht.",
    reauthenticate: "Die Anmeldung ist abgelaufen oder wurde abgelehnt. Melde dich erneut an und versuche es mit demselben Konto.",
    different_account: "Dieser Browser enthält einen ausstehenden Beleg für ein anderes Konto. Melde dich mit dem ursprünglichen Konto an oder prüfe dessen Status.",
    receipt_conflict: "Eine Löschung ist bereits mit einem anderen Beleg verknüpft. Dieser Browser kann sie mit dem aktuellen Beleg nicht verfolgen.",
    receipt_invalid: "Der gespeicherte Beleg ist ungültig oder gehört zu einer anderen Dienstkonfiguration. Es wurde keine neue Anfrage gesendet; lösche ihn nicht, solange der Status unbekannt ist.",
    deletion_unknown: "Die Löschung ist nicht bestätigt und läuft möglicherweise noch. Bewahre die Websitedaten auf, prüfe den Status und versuche es bei Bedarf mit demselben Konto erneut.",
    status_unknown: "Der Status konnte nicht geprüft werden. Bewahre die Websitedaten auf und versuche es später erneut.",
    error: "Der Vorgang konnte nicht abgeschlossen werden; ein Erfolg wird nicht angenommen. Bewahre die Websitedaten auf und versuche es erneut.",
  },
  es: {
    title: "Eliminar tu cuenta de SyncRow",
    description: "Inicia sesión con la cuenta de Google vinculada a SyncRow y confirma la eliminación. Comprueba que sea la cuenta correcta.",
    warning: "Esto elimina permanentemente esa identidad de Firebase y sus datos de SyncRow en la nube. No se puede deshacer. Los registros, copias de seguridad y análisis anteriores pueden tener otros plazos de conservación; las actividades de Strava no se eliminan.",
    anonymous: "Una cuenta anónima está vinculada a su dispositivo y no se puede recuperar ni eliminar desde esta página. Si aún tienes el dispositivo, usa la eliminación de cuenta en la aplicación cuando esté disponible; de lo contrario, esta página no puede autenticar esa cuenta.",
    local: "Esta página no elimina los datos de tus dispositivos ni los perfiles y planes locales compartidos. Gestiónalos en cada dispositivo.",
    privacy: "Conserva los datos de este sitio en el navegador hasta recibir la confirmación: contienen el recibo privado de estado. Quien tenga acceso a él puede consultar el estado.",
    signIn: "Iniciar sesión con Google", signOut: "Cerrar sesión", delete: "Eliminar cuenta", check: "Comprobar estado",
    confirm: "Entiendo que la cuenta mostrada y sus datos en la nube se eliminarán permanentemente.",
    unavailable: "La eliminación de cuentas aún no está configurada o disponible en este sitio. No se ha enviado ninguna solicitud.",
    ready: "Inicia sesión para continuar.", signedIn: "Sesión iniciada como: ", waiting: "Hay un recibo de eliminación guardado en este navegador. Comprueba su estado o inicia sesión con la misma cuenta para reintentar.",
    busy: "Espera…", complete: "Se ha confirmado la eliminación de la cuenta y sus datos de SyncRow en la nube. No incluye datos del dispositivo ni la conservación por terceros.",
    complete_signout_failed: "La eliminación se ha confirmado, pero falló el cierre de sesión local. Cierra esta pestaña.",
    in_progress: "La eliminación está en curso. Conserva los datos del sitio y vuelve a comprobarlo más tarde.",
    not_found: "No se encontró ninguna eliminación para este recibo. Si iniciaste una solicitud, vuelve a intentarlo con la misma cuenta sin borrar los datos del sitio.",
    reauthenticate: "La autenticación ha caducado o se ha rechazado. Inicia sesión de nuevo y reintenta con la misma cuenta.",
    different_account: "Este navegador tiene un recibo pendiente de otra cuenta. Inicia sesión con la cuenta original o comprueba su estado.",
    receipt_conflict: "Ya hay una eliminación asociada a otro recibo. Este navegador no puede seguirla con el recibo actual.",
    receipt_invalid: "El recibo guardado no es válido o pertenece a otra configuración. No se ha enviado otra solicitud; no lo borres mientras se desconozca su estado.",
    deletion_unknown: "La eliminación no se ha confirmado y puede seguir en curso. Conserva los datos del sitio, comprueba el estado y reintenta con la misma cuenta si es necesario.",
    status_unknown: "No se pudo comprobar el estado. Conserva los datos del sitio y vuelve a intentarlo más tarde.",
    error: "No se pudo completar la operación; no se presupone que haya tenido éxito. Conserva los datos del sitio y vuelve a intentarlo.",
  },
  it: {
    title: "Elimina il tuo account SyncRow",
    description: "Accedi con l'account Google collegato a SyncRow e conferma l'eliminazione. Verifica che l'account mostrato sia quello corretto.",
    warning: "Questa operazione elimina definitivamente l'identità Firebase e i suoi dati SyncRow nel cloud. Non può essere annullata. Log, backup e dati di analisi già raccolti possono avere tempi di conservazione diversi; le attività Strava non vengono eliminate.",
    anonymous: "Un account anonimo è legato al suo dispositivo e non può essere recuperato o eliminato da questa pagina. Se hai ancora il dispositivo, usa l'eliminazione dell'account nell'app quando sarà disponibile; altrimenti questa pagina non può autenticare l'account.",
    local: "Questa pagina non elimina i dati sui tuoi dispositivi né i profili e i piani locali condivisi. Gestiscili su ogni dispositivo.",
    privacy: "Conserva i dati di questo sito nel browser fino alla conferma: contengono la ricevuta privata per lo stato. Chiunque vi acceda può controllare lo stato.",
    signIn: "Accedi con Google", signOut: "Esci", delete: "Elimina account", check: "Controlla lo stato",
    confirm: "Comprendo che l'account mostrato e i suoi dati cloud saranno eliminati definitivamente.",
    unavailable: "L'eliminazione dell'account non è ancora configurata o disponibile su questo sito. Nessuna richiesta è stata inviata.",
    ready: "Accedi per continuare.", signedIn: "Accesso effettuato come: ", waiting: "In questo browser è salvata una ricevuta di eliminazione. Controlla lo stato o accedi con lo stesso account per riprovare.",
    busy: "Attendi…", complete: "Eliminazione dell'account e dei suoi dati SyncRow nel cloud confermata. I dati del dispositivo e la conservazione da parte di terzi non sono inclusi.",
    complete_signout_failed: "L'eliminazione è confermata, ma la disconnessione locale non è riuscita. Chiudi questa scheda.",
    in_progress: "Eliminazione in corso. Conserva i dati del sito e controlla più tardi.",
    not_found: "Nessuna eliminazione trovata per questa ricevuta. Se hai avviato una richiesta, accedi con lo stesso account e riprova senza cancellare i dati del sito.",
    reauthenticate: "L'autenticazione è scaduta o è stata rifiutata. Accedi di nuovo e riprova con lo stesso account.",
    different_account: "Questo browser contiene una ricevuta in sospeso per un altro account. Accedi con l'account originale o controllane lo stato.",
    receipt_conflict: "Un'eliminazione è già associata a un'altra ricevuta. Questo browser non può seguirla con la ricevuta attuale.",
    receipt_invalid: "La ricevuta salvata non è valida o appartiene a un'altra configurazione. Nessuna nuova richiesta è stata inviata; non cancellarla finché lo stato è sconosciuto.",
    deletion_unknown: "L'eliminazione non è confermata e potrebbe essere ancora in corso. Conserva i dati del sito, controlla lo stato e riprova con lo stesso account se necessario.",
    status_unknown: "Impossibile controllare lo stato. Conserva i dati del sito e riprova più tardi.",
    error: "Impossibile completare l'operazione; non si presume che sia riuscita. Conserva i dati del sito e riprova.",
  },
};

const elements = Object.fromEntries(
  ["language", "sign-in", "sign-out", "delete", "check", "confirm", "account", "status"]
    .map((id) => [id, document.getElementById(id)])
);
const configured = validateConfig(deletionConfig) && location.origin === "https://syncrow.ing" &&
  !!navigator.locks && !!globalThis.crypto?.getRandomValues;
let language = translations[navigator.language?.slice(0, 2)] ? navigator.language.slice(0, 2) : "en";
let status = configured ? "ready" : "unavailable";
let auth, sdk, currentUser;
let busy = false;

function render() {
  const text = translations[language];
  document.documentElement.lang = language;
  document.title = `SyncRow | ${text.title}`;
  elements.language.value = language;
  document.querySelectorAll("[data-text]").forEach((el) => { el.textContent = text[el.dataset.text]; });
  for (const [id, key] of [["sign-in", "signIn"], ["sign-out", "signOut"], ["delete", "delete"], ["check", "check"]]) {
    elements[id].textContent = text[key];
  }
  elements.account.textContent = currentUser ? text.signedIn + (currentUser.email || currentUser.uid) : "";
  elements.status.textContent = text[status] || text.error;
  let hasReceipt = false;
  if (configured) {
    try { hasReceipt = !!readReceipt(localStorage, deletionConfig.endpoint); }
    catch { status = "receipt_invalid"; elements.status.textContent = text[status]; }
  }
  elements["sign-in"].disabled = !configured || busy;
  elements["sign-out"].disabled = !currentUser || busy;
  elements.confirm.disabled = !currentUser || busy;
  elements.delete.disabled = !currentUser || !elements.confirm.checked || busy;
  elements.check.disabled = !configured || !hasReceipt || busy;
}

async function perform(action, fallback) {
  busy = true;
  status = "busy";
  render();
  try {
    await action();
  } catch (error) {
    status = Object.hasOwn(translations.en, error?.message) ? error.message : fallback;
  } finally {
    busy = false;
    render();
  }
}

elements.language.addEventListener("change", () => { language = elements.language.value; render(); });
elements.confirm.addEventListener("change", render);

elements["sign-in"].addEventListener("click", () => perform(async () => {
  if (!sdk) {
    const app = await import("https://www.gstatic.com/firebasejs/10.14.1/firebase-app.js");
    const firebaseAuth = await import("https://www.gstatic.com/firebasejs/10.14.1/firebase-auth.js");
    const firebaseApp = app.getApps().length ? app.getApp() : app.initializeApp(deletionConfig.firebase);
    auth = firebaseAuth.initializeAuth(firebaseApp, { persistence: firebaseAuth.inMemoryPersistence });
    sdk = firebaseAuth;
  }
  const provider = new sdk.GoogleAuthProvider();
  provider.setCustomParameters({ prompt: "select_account" });
  currentUser = (await sdk.signInWithPopup(auth, provider)).user;
  elements.confirm.checked = false;
  status = "ready";
}, "error"));

elements["sign-out"].addEventListener("click", () => perform(async () => {
  await sdk.signOut(auth);
  currentUser = null;
  elements.confirm.checked = false;
  status = "ready";
}, "error"));

elements.delete.addEventListener("click", () => perform(async () => {
  const provider = new sdk.GoogleAuthProvider();
  provider.setCustomParameters({ prompt: "select_account" });
  await sdk.reauthenticateWithPopup(currentUser, provider);
  await navigator.locks.request("syncrow-account-deletion", async () => {
    const token = await currentUser.getIdToken(true);
    const receipt = prepareReceipt(localStorage, deletionConfig.endpoint, currentUser.uid, crypto);
    await submitDeletion(fetch, deletionConfig.endpoint, token, receipt);
    clearReceipt(localStorage, deletionConfig.endpoint, receipt);
    status = "complete";
    currentUser = null;
    elements.confirm.checked = false;
    try {
      await sdk.signOut(auth);
    } catch {
      status = "complete_signout_failed";
    }
  });
}, "deletion_unknown"));

elements.check.addEventListener("click", () => perform(async () => {
  await navigator.locks.request("syncrow-account-deletion", async () => {
    const saved = readReceipt(localStorage, deletionConfig.endpoint);
    if (!saved) throw new Error("receipt_invalid");
    status = await checkStatus(fetch, deletionConfig.endpoint, saved.receipt);
    if (status === "complete") clearReceipt(localStorage, deletionConfig.endpoint, saved.receipt);
  });
}, "status_unknown"));

if (configured) {
  try { if (readReceipt(localStorage, deletionConfig.endpoint)) status = "waiting"; }
  catch { status = "receipt_invalid"; }
}
render();
