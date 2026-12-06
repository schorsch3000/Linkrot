<?php

declare(strict_types=1);

namespace Linkrot\Auth;

/**
 * What an API token may do. `full` is everything an API token can do; `files` is for devices that are easily lost (a
 * phone): its own files and the state of the server, not the look of the host, its pages or the cleanup.
 */
enum Scope: string
{
    case Full = 'full';
    case Files = 'files';

    /** Whether a token of this scope may use a route that needs $needed. */
    public function allows(self $needed): bool
    {
        return $this === self::Full || $this === $needed;
    }
}
