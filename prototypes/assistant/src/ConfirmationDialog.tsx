import { useRef } from "react";
import * as Dialog from "@radix-ui/react-dialog";
import { ExclamationTriangleIcon, InfoCircledIcon, TrashIcon } from "@radix-ui/react-icons";
import { useScreenPortal } from "./mobile";

export type Confirmation = {
  title: string;
  detail: string;
  label: string;
  cancel?: string;
  danger?: boolean;
  warning?: boolean;
  icon?: typeof InfoCircledIcon;
  facts?: [string, string][];
  valid?: () => boolean;
  action: () => void;
};

export function ConfirmationDialog({ value, dismiss, accept }: { value: Confirmation | null; dismiss: () => void; accept: () => void }) {
  const { screenRef } = useScreenPortal();
  const cancel = useRef<HTMLButtonElement>(null);
  const Icon = value?.icon ?? (value?.danger ? TrashIcon : value?.warning ? ExclamationTriangleIcon : InfoCircledIcon);
  return <Dialog.Root open={value !== null} onOpenChange={open => { if (!open) dismiss(); }}>
    <Dialog.Portal container={screenRef.current ?? undefined}>
      <Dialog.Overlay className="qt-confirm-backdrop" />
      <Dialog.Content className={`qt-confirm-dialog ${value?.danger ? "danger" : value?.warning ? "warning" : ""}`}
        onOpenAutoFocus={event => { event.preventDefault(); cancel.current?.focus(); }}>
        <Dialog.Title><Icon aria-hidden="true" /><span>{value?.title}</span></Dialog.Title>
        <div className="qt-confirm-content">
          {!!value?.facts?.length && <dl className="qt-confirm-facts">{value.facts.map(([name, detail]) => <div key={name}><dt>{name}</dt><dd>{detail}</dd></div>)}</dl>}
          <Dialog.Description>{value?.detail}</Dialog.Description>
        </div>
        <div className="qt-confirm-actions">
          <button ref={cancel} type="button" onClick={dismiss}>{value?.cancel ?? "取消"}</button>
          <button type="button" className="qt-confirm-accept" onClick={accept}>{value?.label}</button>
        </div>
      </Dialog.Content>
    </Dialog.Portal>
  </Dialog.Root>;
}
