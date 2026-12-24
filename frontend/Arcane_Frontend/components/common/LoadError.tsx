interface LoadErrorProps {
  message: string;
  onRetry: () => void;
}

export default function LoadError({ message, onRetry }: LoadErrorProps) {
  return (
    <div role="alert" className="px-4 py-16 text-center">
      <p className="font-semibold text-ink">{message}</p>
      <button
        type="button"
        onClick={onRetry}
        className="mt-4 rounded-md bg-primary px-5 py-2 text-sm font-semibold text-white transition-colors hover:bg-primary-strong"
      >
        다시 시도
      </button>
    </div>
  );
}
