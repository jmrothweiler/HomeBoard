import { beginLogin, cancelLogin, useApp } from '../app'
import { Btn } from './common'

export function Login() {
  const s = useApp()
  const host = s.nextcloud.replace(/^https?:\/\//, '')
  return (
    <div class="login">
      <div class="card">
        <img src="/icon.svg" alt="" />
        <h1>HomeBoard</h1>
        <p>The family calendar, lists, meals and reminders — all kept in your Nextcloud{host ? <> at <b>{host}</b></> : ''}.</p>
        {s.loginBusy ? (
          <>
            <p style={{ color: 'var(--text)' }}>{s.loginBusy}</p>
            {s.loginUrl && <p style={{ fontSize: '.9rem' }}>No tab opened? <a href={s.loginUrl} target="_blank" rel="noopener">Open the Nextcloud sign-in page</a>.</p>}
            <Btn onClick={cancelLogin}>Cancel</Btn>
          </>
        ) : (
          <Btn kind="pri" onClick={beginLogin}>Sign in with Nextcloud</Btn>
        )}
        {s.loginError && <p style={{ color: 'var(--bad)' }}>{s.loginError}</p>}
        <p style={{ fontSize: '.85rem', marginTop: '1.4rem' }}>Nextcloud opens in a new tab and asks you to grant access. Your password never passes through HomeBoard.</p>
      </div>
    </div>
  )
}
