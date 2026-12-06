<?php

declare(strict_types=1);

namespace Linkrot\Tests;

use Linkrot\Auth\Scope;
use Linkrot\Auth\TokenStore;
use Linkrot\Tests\Support\AppTestCase;
use PHPUnit\Framework\Attributes\DataProvider;

final class ScopeTest extends AppTestCase
{
    private function useFilesToken(): void
    {
        $this->token = new TokenStore($this->app->db())->create('phone', scope: Scope::Files);
    }

    /** @return iterable<string, array{string, string, array<string, mixed>|null, string}> */
    public static function notAboutFiles(): iterable
    {
        yield 'settings' => ['GET', '/api/v1/settings', null, ''];
        yield 'change settings' => ['PATCH', '/api/v1/settings', ['show_title' => false], ''];
        yield 'pages' => ['GET', '/api/v1/pages', null, ''];
        yield 'page template' => ['GET', '/api/v1/page-template', null, ''];
        yield 'a page' => ['GET', '/api/v1/pages/imprint', null, ''];
        yield 'write a page' => ['PUT', '/api/v1/pages/imprint', null, "---\ntitle: Imprint\n---\nhello\n"];
        yield 'remove a page' => ['DELETE', '/api/v1/pages/imprint', null, ''];
        yield 'custom file' => ['GET', '/api/v1/custom/css', null, ''];
        yield 'write a custom file' => ['PUT', '/api/v1/custom/css', null, 'body { color: red }'];
        yield 'reset a custom file' => ['DELETE', '/api/v1/custom/css', null, ''];
        yield 'cleanup' => ['POST', '/api/v1/cleanup', null, ''];
    }

    /** @param array<string, mixed>|null $json */
    #[DataProvider('notAboutFiles')]
    public function testAFilesTokenCannotChangeTheHost(string $method, string $path, ?array $json, string $raw): void
    {
        $this->useFilesToken();
        $response = $this->request($method, $path, json: $json, raw: $raw);

        self::assertSame(403, $response->status, $response->body);
        self::assertStringContainsString('"forbidden_scope"', $response->body);
    }

    /** @param array<string, mixed>|null $json */
    #[DataProvider('notAboutFiles')]
    public function testAFullTokenCan(string $method, string $path, ?array $json, string $raw): void
    {
        $response = $this->request($method, $path, json: $json, raw: $raw);

        self::assertNotContains($response->status, [401, 403], $response->body);
    }

    public function testAFilesTokenHandlesFiles(): void
    {
        $this->useFilesToken();
        $id = $this->upload('hello');

        self::assertSame(200, $this->request('GET', '/api/v1/files')->status);
        self::assertSame(200, $this->request('GET', "/api/v1/files/$id")->status);
        self::assertSame(200, $this->request('PATCH', "/api/v1/files/$id", json: ['uses' => 2, 'rm_after' => '2d'])->status);
        self::assertSame(200, $this->request('GET', '/api/v1/health')->status);
        self::assertSame(200, $this->request('GET', '/api/v1/limits')->status);
        self::assertSame(204, $this->request('DELETE', "/api/v1/files/$id")->status);

        [$status, $created] = $this->call('POST', '/api/v1/files', ['name' => 'stdin', 'stream' => true]);
        self::assertSame(201, $status);
        self::assertIsString($created['id']);
        self::assertSame(200, $this->request('POST', "/api/v1/files/{$created['id']}/seal", json: ['size' => 0, 'sha256' => hash('sha256', '')])->status);
    }

    public function testTooLittleScopeIsNoFailedAttempt(): void
    {
        $this->useFilesToken();
        for ($i = 0; $i < 15; ++$i) {
            self::assertSame(403, $this->request('GET', '/api/v1/settings')->status);
        }

        self::assertSame(200, $this->request('GET', '/api/v1/files')->status, 'the rate limiter only counts unknown tokens');
    }

    public function testARevokedTokenIsUnauthorizedNotForbidden(): void
    {
        $this->useFilesToken();
        new TokenStore($this->app->db())->delete('phone');

        self::assertSame(401, $this->request('GET', '/api/v1/settings')->status);
    }

    public function testExistingTokensKeepTheFullScope(): void
    {
        self::assertSame(Scope::Full, new TokenStore($this->app->db())->scopeOf('test'));
        self::assertNull(new TokenStore($this->app->db())->scopeOf('nobody'));
        self::assertSame(
            [['name' => 'test', 'scope' => 'full', 'last_used_at' => null]],
            new TokenStore($this->app->db())->list(),
        );
    }

    public function testFullAllowsEverythingFilesOnlyFiles(): void
    {
        self::assertTrue(Scope::Full->allows(Scope::Full));
        self::assertTrue(Scope::Full->allows(Scope::Files));
        self::assertTrue(Scope::Files->allows(Scope::Files));
        self::assertFalse(Scope::Files->allows(Scope::Full));
    }
}
