<?php

declare(strict_types=1);

namespace Linkrot\Api;

use Linkrot\Auth\Authenticator;
use Linkrot\Config;
use Linkrot\Duration;
use Linkrot\Http\Request;
use Linkrot\Http\Response;

/** What a client may choose on this host, so that it can offer the choices instead of guessing them. */
final readonly class LimitsController
{
    public function __construct(private Config $config, private Authenticator $authenticator) {}

    /** GET /api/v1/limits */
    public function show(Request $request): Response
    {
        $name = $this->authenticator->authenticate($request);

        return Response::json([
            'rm_after' => [
                'default' => $this->config->defaultRmAfter,
                'default_seconds' => Duration::parse($this->config->defaultRmAfter),
                'max' => $this->config->maxRmAfter,
                'max_seconds' => Duration::parse($this->config->maxRmAfter),
            ],
            'uses' => ['default' => $this->config->defaultUses],
            'max_file_size' => $this->config->maxFileSize > 0 ? $this->config->maxFileSize : null,
            'quota' => $this->config->quota > 0 ? $this->config->quota : null,
            'chunk_size' => $this->config->chunkSize,
            'token' => ['name' => $name, 'scope' => $name === null ? null : $this->authenticator->scopeOf($name)?->value],
        ]);
    }
}
