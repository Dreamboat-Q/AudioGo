import { describe, it, expect, beforeEach, mock } from 'bun:test';
import { render, screen, cleanup, fireEvent, renderHook } from '@testing-library/react';
import { HelpDialog, useHelpDialog } from './HelpDialog';

beforeEach(() => {
  cleanup();
  HTMLDialogElement.prototype.showModal = mock();
  HTMLDialogElement.prototype.close = mock();
});

describe('HelpDialog Component', () => {
  it('renders nothing when activeKey is null', () => {
    const dialogRef = { current: null };
    const result = render(<HelpDialog activeKey={null} onClose={mock()} dialogRef={dialogRef} />);
    expect(result.container.textContent).toBe('');
  });

  it('renders content when activeKey is valid', () => {
    const dialogRef = { current: null };
    render(<HelpDialog activeKey="connection-metrics" onClose={mock()} dialogRef={dialogRef} />);
    expect(screen.getByText('Connection Metrics')).toBeTruthy();
    expect(screen.getByText(/The main value is a path estimate/)).toBeTruthy();
  });

  it('calls onClose when close button is clicked', () => {
    const onClose = mock();
    const dialogRef = { current: null };
    render(<HelpDialog activeKey="connection-metrics" onClose={onClose} dialogRef={dialogRef} />);
    fireEvent.click(screen.getByLabelText('Close help'));
    expect(onClose).toHaveBeenCalled();
  });
});

describe('useHelpDialog Hook', () => {
  it('initializes with null activeKey', () => {
    const { result } = renderHook(() => useHelpDialog());
    expect(result.current.activeKey).toBeNull();
  });

  it('renderHelpButton returns a button that opens dialog', () => {
    const { result } = renderHook(() => useHelpDialog());

    render(<>{result.current.renderHelpButton('connection-metrics')}</>);
    const btn = screen.getByLabelText('Help');

    // Assign a mock dialog element to the ref to test showModal
    const mockDialog = document.createElement('dialog');
    mockDialog.showModal = mock();
    // eslint-disable-next-line @typescript-eslint/no-explicit-any
    (result.current.dialogRef as any).current = mockDialog;

    fireEvent.click(btn);

    expect(mockDialog.showModal).toHaveBeenCalled();
  });
});
