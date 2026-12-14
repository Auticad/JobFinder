/** Pagine pubbliche (accesso, recupero password): stessa impaginazione del login. */
export default function AuthLayout({ children }) {
  return (
    <div className="login-layout">
      <section className="login-hero">
        <div className="brand">
          <span className="brand-mark">J</span> JobFinder
        </div>
        <h1>Trova il lavoro giusto per te.</h1>
        <p>Cerca tra gli annunci, salva le offerte che ti interessano e tieni traccia delle tue candidature.</p>
      </section>
      <section className="login-panel">{children}</section>
    </div>
  );
}
