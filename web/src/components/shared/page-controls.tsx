"use client";

import { Button } from "@/components/ui/button";
import type { PageInfo } from "@/types/api";

interface PageControlsProps {
  page: PageInfo | undefined;
  onPageChange: (page: number) => void;
}

/** Previous / next for a paged list; hidden while the list fits on one page. */
export function PageControls({ page, onPageChange }: PageControlsProps) {
  if (!page || page.totalPages <= 1) return null;
  return (
    <div className="flex items-center justify-between">
      <p className="text-xs text-muted-foreground">
        Page {page.number + 1} of {page.totalPages}
      </p>
      <div className="flex gap-2">
        <Button
          variant="outline"
          size="sm"
          disabled={page.number === 0}
          onClick={() => onPageChange(Math.max(0, page.number - 1))}
        >
          Previous
        </Button>
        <Button
          variant="outline"
          size="sm"
          disabled={page.number >= page.totalPages - 1}
          onClick={() => onPageChange(Math.min(page.totalPages - 1, page.number + 1))}
        >
          Next
        </Button>
      </div>
    </div>
  );
}
