import { useState } from 'react';
import contract from '../../docs/openapi.json';
import { useI18n } from './i18n-react.tsx';
import type { TranslationKey } from './i18n.ts';
import { apiZh } from './api-i18n.ts';
type Operation = { operationId: string; summary?: string; parameters?: unknown; requestBody?: unknown; responses?: unknown; security?: unknown[] };
const methods = new Set(['get', 'post', 'put', 'patch', 'delete', 'head', 'options']);
const operations = Object.entries(contract.paths).flatMap(([path, value]) => Object.entries(value).filter(([method]) => methods.has(method)).map(([method, operation]) => ({ path, method, operation: operation as Operation })));
export function ApiReference() {
  const { t } = useI18n();
  const [search, setSearch] = useState(''), [notice, setNotice] = useState<TranslationKey | ''>('');
  const summary = (operation: Operation) => { const key = `api_${operation.operationId}`; return Object.hasOwn(apiZh, key) ? t(key as TranslationKey) : operation.summary; };
  const visible = operations.filter(item => `${item.path} ${item.method} ${item.operation.summary} ${summary(item.operation)}`.toLowerCase().includes(search.toLowerCase()));
  return <section className="api-reference"><div className="page-heading"><p className="eyebrow">OpenAPI {contract.openapi}</p><h1>{t('apiTitle')}</h1><p className="muted">{t('apiHint')}</p></div><label>{t('searchApi')}<input type="search" value={search} onChange={e => setSearch(e.target.value)}/></label>{notice && <p role="status">{t(notice)}</p>}
    <div className="api-operations">{visible.map(({ path, method, operation }) => {
      const security = (operation.security ?? []).flatMap(requirement => Object.keys(requirement as Record<string, unknown>));
      const example = `curl --request ${method.toUpperCase()} 'http://127.0.0.1:8080${path}'${security.includes('bearerAuth') ? " --header 'Authorization: Bearer <ACCESS_TOKEN>'" : ''}${security.includes('maskedCsrf') ? " --header 'X-XSRF-TOKEN: <MASKED_CSRF>'" : ''}${security.some(name => name.endsWith('Cookie')) ? " --cookie '<REQUIRED_COOKIES>'" : ''}${operation.requestBody ? " --header 'Content-Type: application/json' --data '<REQUEST_JSON_FROM_CONTRACT>'" : ''}`;
      return <details className="panel" key={method + path}><summary><span className={'method method-' + method}>{method.toUpperCase()}</span><code>{path}</code></summary><p>{summary(operation)}</p>
      {([['apiParameters', operation.parameters], ['apiRequest', operation.requestBody], ['apiResponses', operation.responses], ['apiSecurity', operation.security ?? []]] as const).map(([label, value]) => value !== undefined && <details key={label}><summary>{t(label)}</summary><pre>{JSON.stringify(value, null, 2)}</pre></details>)}
      <pre>{example}</pre><button onClick={() => { navigator.clipboard?.writeText(example).then(() => setNotice('copiedExample')).catch(() => setNotice('copyUnavailable')); if (!navigator.clipboard) setNotice('copyUnavailable'); }}>{t('copyExample')}</button></details>;
    })}</div><section className="panel api-schemas"><h2>JSON Schema</h2>{Object.entries(contract.components.schemas).map(([name, schema]) => <details key={name}><summary>{name}</summary><pre>{JSON.stringify(schema, null, 2)}</pre></details>)}</section>
  </section>;
}
