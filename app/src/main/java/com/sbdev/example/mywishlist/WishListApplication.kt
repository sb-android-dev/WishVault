package com.sbdev.example.mywishlist

import android.app.Application
import com.sbdev.example.mywishlist.data.db.WishListDatabase
import com.sbdev.example.mywishlist.data.repositories.WishListRepository
import com.sbdev.example.mywishlist.ui.filterItemDialog.FilterItemViewModelFactory
import com.sbdev.example.mywishlist.ui.wishList.WishListViewModelFactory
import org.kodein.di.Kodein
import org.kodein.di.KodeinAware
import org.kodein.di.android.x.androidXModule
import org.kodein.di.generic.bind
import org.kodein.di.generic.instance
import org.kodein.di.generic.provider
import org.kodein.di.generic.singleton

class WishListApplication: Application(), KodeinAware {

    override val kodein: Kodein = Kodein.lazy {
        import(androidXModule(this@WishListApplication))

        bind() from singleton { WishListDatabase(instance()) }
        bind() from singleton { WishListRepository(instance()) }
        bind() from provider {
            WishListViewModelFactory(instance())
        }
        bind() from provider {
            FilterItemViewModelFactory(instance())
        }
    }


}