import { expect, it } from 'vitest';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { renderPage } from '../test/renderPage';
import { WebhooksPage } from './WebhooksPage';

it('shows all deliveries again when the endpoint they were filtered by is deleted', async () => {
  const user = userEvent.setup();
  let endpoints = ['orders', 'payments'];
  renderPage(<WebhooksPage />, (call) => {
    const [, path] = call.split(' ');
    if (call.startsWith('DELETE')) endpoints = endpoints.filter((e) => !path.endsWith(`/${e}`));
    if (path.includes('/webhook-events')) {
      const wanted = new URLSearchParams(path.split('?')[1]).get('endpointId');
      const items = endpoints.filter((e) => !wanted || e === wanted).map((e) => ({ id: e, endpointName: e, eventType: 'test', status: 'PROCESSED', attempts: 1, duplicateCount: 0 }));
      return { items, page: 0, totalPages: 1 };
    }
    return endpoints.map((e) => ({ id: e, name: e, enabled: true, signatureScheme: 'DEVFLOW_HMAC_SHA256', receiveUrl: `http://localhost/${e}` }));
  });

  await user.selectOptions(await screen.findByLabelText('Filter by endpoint'), await screen.findByRole('option', { name: 'orders' }));
  await waitFor(() => expect(screen.queryByRole('button', { name: 'payments · test' })).not.toBeInTheDocument());
  await user.click(screen.getAllByRole('button', { name: 'Delete' })[0]);
  await user.click(within(screen.getByRole('dialog', { name: 'Delete endpoint?' })).getByRole('button', { name: 'Delete' }));

  expect(await screen.findByRole('button', { name: 'payments · test' })).toBeInTheDocument();
  expect(screen.getByLabelText('Filter by endpoint')).toHaveValue('');
});
