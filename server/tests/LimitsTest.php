<?php

declare(strict_types=1);

namespace Linkrot\Tests;

use Linkrot\Auth\Scope;
use Linkrot\Auth\TokenStore;
use Linkrot\Config;
use Linkrot\Tests\Support\AppTestCase;

final class LimitsTest extends AppTestCase
{
    protected function config(): Config
    {
        return new Config(baseUrl: 'https://lr.example', chunkSize: 10, maxFileSize: 5000, defaultRmAfter: '2d', maxRmAfter: '30d', defaultUses: 3, quota: 100_000);
    }

    public function testTellsWhatAClientMayChoose(): void
    {
        [$status, $limits] = $this->call('GET', '/api/v1/limits');

        self::assertSame(200, $status);
        self::assertSame([
            'rm_after' => ['default' => '2d', 'default_seconds' => 2 * 86400, 'max' => '30d', 'max_seconds' => 30 * 86400],
            'uses' => ['default' => 3],
            'max_file_size' => 5000,
            'quota' => 100_000,
            'chunk_size' => 10,
            'token' => ['name' => 'test', 'scope' => 'full'],
        ], $limits);
    }

    public function testNamesTheScopeOfAFilesToken(): void
    {
        $this->token = new TokenStore($this->app->db())->create('phone', scope: Scope::Files);

        self::assertSame(['name' => 'phone', 'scope' => 'files'], $this->call('GET', '/api/v1/limits')[1]['token']);
    }

    public function testNeedsAToken(): void
    {
        self::assertSame(401, $this->request('GET', '/api/v1/limits', auth: false)->status);
    }
}
