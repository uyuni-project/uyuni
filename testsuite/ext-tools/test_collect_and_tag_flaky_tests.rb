# Copyright (c) 2026 SUSE LLC.
# SPDX-License-Identifier: MIT

# Unit tests for collect_and_tag_flaky_tests.rb
#
# Usage: ruby ext-tools/test_collect_and_tag_flaky_tests.rb

require 'minitest/autorun'
require 'tmpdir'
require_relative 'collect_and_tag_flaky_tests'

# Tests how the Cucumber feature files get tagged for the cards of the GitHub board
class TagCucumberFeatureFilesTest < Minitest::Test
  # Runs the tagging on a temporary feature file with the given content and returns the new content
  def tag(content, cards)
    Dir.mktmpdir do |dir|
      path = File.join(dir, 'my.feature')
      File.write(path, content)
      Dir.chdir(dir) { capture_io { tag_cucumber_feature_files(dir, cards, 'flaky', /Feature:(.*)Scenario:(.*)/) } }
      File.read(path)
    end
  end

  # Builds a board card for a scenario of "My feature"
  def card(scenario)
    { title: "Feature: My feature | Scenario: #{scenario}", url: 'https://example.com/issues/1' }
  end

  # The feature and the scenario get the tag, and the feature gets the link to the card
  def test_tags_feature_and_scenario_and_adds_card_link
    content = <<~GHERKIN
      Feature: My feature

        Scenario: My scenario
          Given a step
    GHERKIN
    expected = <<~GHERKIN
      @flaky
      Feature: My feature
        * Related GitHub Card: https://example.com/issues/1

      @flaky
        Scenario: My scenario
          Given a step
    GHERKIN
    assert_equal expected, tag(content, [card('My scenario')])
  end

  # A card must tag only the scenario with exactly its name, not one that merely starts with it
  def test_does_not_tag_a_scenario_with_a_longer_name
    content = <<~GHERKIN
      Feature: My feature

        Scenario: My scenario with extras
          Given a step

        Scenario: My scenario
          Given a step
    GHERKIN
    result = tag(content, [card('My scenario')])
    assert_includes result, "@flaky\n  Scenario: My scenario\n"
    refute_includes result, "@flaky\n  Scenario: My scenario with extras"
  end

  # Tagging a feature that already has the same card link keeps the link
  def test_keeps_an_identical_card_link
    content = <<~GHERKIN
      Feature: My feature
        * Related GitHub Card: https://example.com/issues/1

        Scenario: My scenario
          Given a step
    GHERKIN
    assert_includes tag(content, [card('My scenario')]), "  * Related GitHub Card: https://example.com/issues/1\n"
  end

  # Tagging a feature whose card link points to another card replaces the link
  def test_replaces_an_outdated_card_link
    content = <<~GHERKIN
      Feature: My feature
        * Related GitHub Card: https://example.com/issues/0

        Scenario: My scenario
          Given a step
    GHERKIN
    result = tag(content, [card('My scenario')])
    assert_includes result, 'https://example.com/issues/1'
    refute_includes result, 'https://example.com/issues/0'
  end
end
