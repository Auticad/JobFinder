import { describe, expect, it } from 'vitest';
import { passwordProblem } from '../components/NewPasswordFields.jsx';

describe('passwordProblem', () => {
  it('accetta una password valida e confermata', () => {
    expect(passwordProblem('Segreta2030', 'Segreta2030', 'mario')).toBeNull();
  });

  it('segnala le password deboli con le stesse regole del server', () => {
    expect(passwordProblem('', '', 'mario')).toMatch(/Inserisci/);
    expect(passwordProblem('ab1', 'ab1', 'mario')).toMatch(/almeno 8/);
    expect(passwordProblem('solamente', 'solamente', 'mario')).toMatch(/lettera e una cifra/);
    expect(passwordProblem('12345678', '12345678', 'mario')).toMatch(/lettera e una cifra/);
    expect(passwordProblem('Mario2030', 'Mario2030', 'mario2030')).toMatch(/username/);
  });

  it('controlla che le due password coincidano', () => {
    expect(passwordProblem('Segreta2030', 'Segreta2031', 'mario')).toMatch(/non coincidono/);
  });
});
