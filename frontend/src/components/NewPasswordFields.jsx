import { useState } from 'react';

/** Stesse regole del server (PasswordPolicy): restituisce il problema o null. */
export function passwordProblem(password, confirm, username) {
  if (!password) return 'Inserisci la nuova password';
  if (password.length < 8) return 'La password deve avere almeno 8 caratteri';
  if (!/[A-Za-z]/.test(password) || !/\d/.test(password)) return 'La password deve contenere almeno una lettera e una cifra';
  if (username && password.toLowerCase() === username.toLowerCase()) return 'La password non può essere uguale allo username';
  if (password !== confirm) return 'Le due password non coincidono';
  return null;
}

/** Nuova password + conferma, con pulsante Mostra/Nascondi e regole visibili. */
export default function NewPasswordFields({ password, confirm, onPassword, onConfirm, disabled, idPrefix = 'new' }) {
  const [show, setShow] = useState(false);
  return (
    <>
      <label htmlFor={`${idPrefix}-password`}>Nuova password</label>
      <div className="password-field">
        <input
          id={`${idPrefix}-password`}
          type={show ? 'text' : 'password'}
          autoComplete="new-password"
          value={password}
          onChange={(e) => onPassword(e.target.value)}
          disabled={disabled}
          aria-describedby={`${idPrefix}-hint`}
        />
        <button
          type="button"
          className="link-button"
          onClick={() => setShow((v) => !v)}
          aria-label={show ? 'Nascondi password' : 'Mostra password'}
        >
          {show ? 'Nascondi' : 'Mostra'}
        </button>
      </div>
      <p id={`${idPrefix}-hint`} className="field-hint">
        Almeno 8 caratteri, con almeno una lettera e una cifra.
      </p>
      <label htmlFor={`${idPrefix}-confirm`}>Ripeti la nuova password</label>
      <input
        id={`${idPrefix}-confirm`}
        type={show ? 'text' : 'password'}
        autoComplete="new-password"
        value={confirm}
        onChange={(e) => onConfirm(e.target.value)}
        disabled={disabled}
      />
    </>
  );
}
