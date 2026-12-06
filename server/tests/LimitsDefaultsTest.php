<?php

declare(strict_types=1);

namespace Linkrot\Tests;

use Linkrot\Config;
use Linkrot\Tests\Support\AppTestCase;

final class LimitsDefaultsTest extends AppTestCase
{
    protected function config(): Config
    {
        return new Config(baseUrl: 'https://lr.example');
    }

    public function testNoLimitIsNull(): void
    {
        $limits = $this->call('GET', '/api/v1/limits')[1];

        self::assertSame(['default' => '1w', 'default_seconds' => 7 * 86400, 'max' => '1y', 'max_seconds' => 365 * 86400], $limits['rm_after']);
        self::assertSame(['default' => null], $limits['uses']);
        self::assertNull($limits['max_file_size']);
        self::assertNull($limits['quota']);
    }
}
