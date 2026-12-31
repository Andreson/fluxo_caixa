import { render, screen } from '@testing-library/react'
import { expect, test } from 'vitest'
import { App } from '../../src/app/App'

test('exibe o nome do sistema', () => {
  render(<App />)
  expect(screen.getByRole('heading', { name: 'Fluxo de Caixa' })).toBeTruthy()
})
