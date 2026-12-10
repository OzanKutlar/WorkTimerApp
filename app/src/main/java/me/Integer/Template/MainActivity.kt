package me.Integer.Template

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import me.Integer.Template.databinding.ActivityMainBinding

/**
 * Entry point of the template app.
 *
 * This activity is intentionally minimal. It inflates [ActivityMainBinding] and hands the
 * view over to the window, leaving the rest of the UI for the developer to build on.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
    }
}
